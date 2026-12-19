"""Operational Health Telemetry & WAL-Safe Online SQLite Backup Helper.

Provides:
- Volume disk usage & per-database file size metrics for Fly.io `/app/data`.
- Aggregated operational alerts (revoked/expiring Stockbit cron session, disk threshold,
  BEI ARB schedule expiry countdown, and latest LIVE_SCAN errors).
- Crash-consistent online SQLite `.backup()` + streaming gzip snapshots for whitelisted
  databases (`alpha`, `tracker`, `ohlcv_backup`), explicitly excluding credential stores.
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import sqlite3
import tempfile
from typing import Any, Optional

from alpha.bei_rules import describe_active_arb_rule
from alpha.db import DEFAULT_DB_PATH, get_conn, resolve_db_path
from alpha.stockbit_cron_session import get_cron_stockbit_session_status

WIB_TZ = timezone(timedelta(hours=7))

DISK_WARN_PCT = 80.0
DISK_CRIT_PCT = 90.0
ARB_EXPIRY_WARN_DAYS = 14

BACKUP_ALLOWED_DBS: tuple[str, ...] = ("alpha", "tracker", "ohlcv_backup")


def _file_size_with_wal(path: Path) -> float:
    total = 0
    for suffix in ("", "-wal", "-shm"):
        p = Path(f"{path}{suffix}")
        try:
            if p.exists():
                total += p.stat().st_size
        except OSError:
            pass
    return round(total / (1024.0 * 1024.0), 3)


def _resolve_whitelisted_db_path(db_name: str, *, db_path: Optional[Path | str] = None) -> Path:
    name = (db_name or "").strip().lower()
    if name not in BACKUP_ALLOWED_DBS:
        raise ValueError(
            f"Database '{db_name}' tidak diizinkan untuk backup. Pilih: {', '.join(BACKUP_ALLOWED_DBS)}."
        )
    alpha_p = resolve_db_path(db_path)
    data_dir = alpha_p.parent
    if name == "alpha":
        return alpha_p
    if name == "tracker":
        env_p = os.getenv("TRACKER_SQLITE_PATH", "").strip()
        return Path(env_p) if (env_p and db_path is None) else (data_dir / "tracker.db")
    if name == "ohlcv_backup":
        env_p = os.getenv("OHLCV_BACKUP_SQLITE_PATH", "").strip()
        return Path(env_p) if (env_p and db_path is None) else (data_dir / "ohlcv_backup.db")
    raise ValueError(f"Unsupported backup target: {db_name}")


def get_volume_disk_health(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Return filesystem disk metrics for the SQLite data directory and per-DB sizes."""
    alpha_p = resolve_db_path(db_path)
    data_dir = alpha_p.parent
    data_dir.mkdir(parents=True, exist_ok=True)
    usage = shutil.disk_usage(data_dir)
    total_mb = round(usage.total / (1024.0 * 1024.0), 2)
    used_mb = round(usage.used / (1024.0 * 1024.0), 2)
    free_mb = round(usage.free / (1024.0 * 1024.0), 2)
    used_pct = round((usage.used / usage.total) * 100.0, 1) if usage.total > 0 else 0.0

    cache_env = os.getenv("CACHE_SQLITE_PATH", "").strip()
    cache_p = Path(cache_env) if (cache_env and db_path is None) else (data_dir / "cache.db")
    db_sizes = {
        "alpha": _file_size_with_wal(alpha_p),
        "tracker": _file_size_with_wal(_resolve_whitelisted_db_path("tracker", db_path=db_path)),
        "ohlcv_backup": _file_size_with_wal(_resolve_whitelisted_db_path("ohlcv_backup", db_path=db_path)),
        "cache": _file_size_with_wal(cache_p),
    }
    return {
        "dataDir": str(data_dir),
        "totalMb": total_mb,
        "usedMb": used_mb,
        "freeMb": free_mb,
        "usedPct": used_pct,
        "diskWarning": used_pct >= DISK_WARN_PCT,
        "diskCritical": used_pct >= DISK_CRIT_PCT,
        "dbSizesMb": db_sizes,
    }


def _read_latest_live_scan(db_path: Optional[Path | str] = None) -> Optional[dict[str, Any]]:
    alpha_p = resolve_db_path(db_path)
    if not alpha_p.exists():
        return None
    try:
        conn = get_conn(alpha_p)
        row = conn.execute(
            """
            SELECT started_at, finished_at, stats
            FROM run_log
            WHERE run_type='LIVE_SCAN'
            ORDER BY id DESC
            LIMIT 1
            """
        ).fetchone()
    except Exception:
        return None
    if not row:
        return None
    stats: dict[str, Any] = {}
    try:
        stats = json.loads(row["stats"] or "{}")
    except Exception:
        stats = {}
    errors = stats.get("errors") if isinstance(stats.get("errors"), list) else []
    return {
        "startedAt": row["started_at"],
        "finishedAt": row["finished_at"],
        "status": stats.get("status"),
        "latestIhsDate": stats.get("latest_ihsg_date"),
        "scanned": stats.get("scanned", 0),
        "withFundamentals": stats.get("with_fundamentals", 0),
        "brokerSnapshotsSaved": stats.get("broker_snapshots_saved", 0),
        "stockbitStopReason": stats.get("stockbit_stop_reason"),
        "errorsCount": len(errors),
        "errorsSample": errors[:5],
    }


def get_ops_health(db_path: Optional[Path | str] = None) -> dict[str, Any]:
    """Return consolidated operational health & actionable alerts in Bahasa Indonesia."""
    today_wib = datetime.now(WIB_TZ).strftime("%Y-%m-%d")
    disk = get_volume_disk_health(db_path)
    sb = get_cron_stockbit_session_status(db_path=db_path)
    last_scan = _read_latest_live_scan(db_path)
    arb_rule = describe_active_arb_rule(today_wib)

    alerts: list[str] = []
    severity = "OK"

    def _raise(level: str, msg: str) -> None:
        nonlocal severity
        alerts.append(msg)
        if level == "DEGRADED" or (level == "WARN" and severity == "OK"):
            severity = level

    if disk["diskCritical"]:
        _raise("DEGRADED", f"Disk volume SQLite hampir penuh ({disk['usedPct']:.1f}%, sisa {disk['freeMb']:.1f} MB).")
    elif disk["diskWarning"]:
        _raise("WARN", f"Penggunaan disk volume SQLite tinggi ({disk['usedPct']:.1f}%, sisa {disk['freeMb']:.1f} MB).")

    if sb.get("configured"):
        if sb.get("revoked"):
            reason = sb.get("lastError") or "TOKEN_EXPIRED"
            _raise(
                "DEGRADED",
                f"Sesi Stockbit cron ditolak server ({reason}). Login ulang Stockbit di tab Incognito khusus server lalu update secrets Fly.io.",
            )
        elif sb.get("hasRefreshToken") and not sb.get("refreshValid"):
            _raise("DEGRADED", "Refresh token Stockbit server sudah expired. Perbarui secrets Fly.io segera.")
        elif sb.get("needsRenewalSoon"):
            rem = sb.get("refreshRemainingHours")
            _raise("WARN", f"Refresh token Stockbit server tinggal ~{rem} jam lagi. Siapkan pembaruan secrets Fly.io.")

    days_rem = arb_rule.get("days_remaining")
    if isinstance(days_rem, int) and 0 <= days_rem <= ARB_EXPIRY_WARN_DAYS:
        _raise(
            "WARN",
            f"Jadwal ARB 7% BEI ({arb_rule.get('effective_window')}) berakhir dalam {days_rem} hari. "
            "Cek pengumuman BEI lalu set env BEI_ARB_PCT_OVERRIDE=7|15|SYMMETRIC (atau BEI_ARB_7_END_DATE_OVERRIDE).",
        )

    if last_scan:
        if str(last_scan.get("status") or "").upper() not in {"", "OK"}:
            _raise("DEGRADED", f"LIVE_SCAN terakhir berstatus {last_scan.get('status')}.")
        elif int(last_scan.get("errorsCount") or 0) > 0:
            _raise("WARN", f"LIVE_SCAN terakhir mencatat {last_scan['errorsCount']} error parsial.")

    return {
        "status": "OK",
        "overallStatus": severity,
        "alerts": alerts,
        "diskHealth": disk,
        "stockbitCronSession": sb,
        "latestLiveScan": last_scan,
        "activeArbRule": arb_rule,
        "backupAllowedDbs": list(BACKUP_ALLOWED_DBS),
        "checkedAtWib": datetime.now(WIB_TZ).isoformat(timespec="seconds"),
    }


def create_consistent_sqlite_backup_gz(
    db_name: str,
    *,
    db_path: Optional[Path | str] = None,
) -> tuple[Path, str]:
    """Create a WAL-consistent online SQLite backup compressed as gzip in a temp file.

    Caller is responsible for removing the returned temporary `.db.gz` file after streaming.
    """
    src_path = _resolve_whitelisted_db_path(db_name, db_path=db_path)
    if not src_path.exists():
        raise FileNotFoundError(f"Database '{db_name}' belum tersedia di {src_path.name}.")

    stamp = datetime.now(WIB_TZ).strftime("%Y%m%d-%H%M%S")
    download_name = f"sahambot-{db_name.lower()}-{stamp}.db.gz"

    fd_raw, raw_tmp = tempfile.mkstemp(prefix=f"sahambot_bak_{db_name}_", suffix=".db")
    os.close(fd_raw)
    fd_gz, gz_tmp = tempfile.mkstemp(prefix=f"sahambot_bak_{db_name}_", suffix=".db.gz")
    os.close(fd_gz)
    raw_path = Path(raw_tmp)
    gz_path = Path(gz_tmp)

    src_conn: Optional[sqlite3.Connection] = None
    dst_conn: Optional[sqlite3.Connection] = None
    try:
        src_conn = sqlite3.connect(f"file:{src_path.resolve()}?mode=ro", uri=True, timeout=30.0)
        dst_conn = sqlite3.connect(str(raw_path), timeout=30.0)
        src_conn.backup(dst_conn, pages=250)
        dst_conn.commit()
    except Exception:
        for p in (raw_path, gz_path):
            try:
                p.unlink(missing_ok=True)
            except OSError:
                pass
        raise
    finally:
        if dst_conn is not None:
            dst_conn.close()
        if src_conn is not None:
            src_conn.close()

    try:
        with raw_path.open("rb") as f_in, gzip.open(gz_path, "wb", compresslevel=6) as f_out:
            shutil.copyfileobj(f_in, f_out, length=256 * 1024)
    except Exception:
        gz_path.unlink(missing_ok=True)
        raise
    finally:
        raw_path.unlink(missing_ok=True)

    return gz_path, download_name
