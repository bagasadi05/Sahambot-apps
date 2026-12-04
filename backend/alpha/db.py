"""SQLite WAL storage layer for Alpha Engine v2.0 (prices, signal_log, run_log)."""

from __future__ import annotations

import os
import sqlite3
import threading
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator, Optional

DEFAULT_DB_PATH = Path(
    os.getenv("ALPHA_DB_PATH", str(Path(__file__).resolve().parent.parent / "data" / "alpha.db"))
)

_local = threading.local()
_init_lock = threading.Lock()
_initialized_dbs: set[tuple[str, int]] = set()

SCHEMA_SQL = """
PRAGMA busy_timeout=30000;
PRAGMA journal_mode=WAL;
PRAGMA synchronous=NORMAL;
PRAGMA foreign_keys=ON;

CREATE TABLE IF NOT EXISTS prices (
    ticker TEXT NOT NULL,
    date TEXT NOT NULL,
    open REAL,
    high REAL,
    low REAL,
    close REAL,
    volume REAL,
    PRIMARY KEY (ticker, date)
);

CREATE TABLE IF NOT EXISTS signal_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    signal_date TEXT NOT NULL,
    ticker TEXT NOT NULL,
    source TEXT NOT NULL DEFAULT 'BACKFILL',
    engine_version TEXT NOT NULL DEFAULT 'v1',
    regime_stock TEXT,
    regime_ihsg TEXT,
    score_raw REAL,
    score_final REAL,
    confidence REAL,
    decision TEXT,
    vetos_active TEXT,
    veto_primary TEXT,
    pillar_scores TEXT,
    active_pillars TEXT,
    entry_ref REAL,
    stop_loss REAL,
    tp1 REAL,
    tp2 REAL,
    net_rr REAL,
    ihsg_ret_20d REAL,
    excess_20d REAL,
    outcome_5d REAL,
    outcome_20d REAL,
    outcome_60d REAL,
    mfe_20d REAL,
    mae_20d REAL,
    entry_hit INTEGER,
    tp1_hit INTEGER,
    sl_hit INTEGER,
    sl_first INTEGER,
    outcome_status TEXT NOT NULL DEFAULT 'PENDING',
    created_at TEXT DEFAULT (datetime('now')),
    UNIQUE(signal_date, ticker, source, engine_version)
);
CREATE INDEX IF NOT EXISTS idx_signal_ticker_date ON signal_log(ticker, signal_date);
CREATE INDEX IF NOT EXISTS idx_signal_decision_date ON signal_log(decision, signal_date);
CREATE INDEX IF NOT EXISTS idx_signal_outcome_status ON signal_log(outcome_status);
CREATE INDEX IF NOT EXISTS idx_signal_engine_version ON signal_log(engine_version, source);

CREATE TABLE IF NOT EXISTS run_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    run_type TEXT NOT NULL,
    started_at TEXT DEFAULT (datetime('now')),
    finished_at TEXT DEFAULT (datetime('now')),
    stats TEXT
);

CREATE TABLE IF NOT EXISTS broker_snapshot (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    signal_id INTEGER NOT NULL UNIQUE REFERENCES signal_log(id),
    ticker TEXT NOT NULL,
    signal_date TEXT NOT NULL,
    snapshot_json TEXT NOT NULL,
    fetched_at TEXT DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_broker_snapshot_ticker_date ON broker_snapshot(ticker, signal_date);

CREATE TABLE IF NOT EXISTS paper_portfolio (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    signal_id INTEGER NOT NULL UNIQUE REFERENCES signal_log(id),
    ticker TEXT NOT NULL,
    engine_version TEXT NOT NULL DEFAULT 'v1',
    entry_date TEXT NOT NULL,
    entry_price REAL NOT NULL,
    stop_loss REAL,
    tp1 REAL,
    exit_rule TEXT NOT NULL DEFAULT 'exit_partial',
    fill_assumption TEXT NOT NULL DEFAULT 'NEXT_OPEN_PLUS_1_TICK',
    status TEXT NOT NULL DEFAULT 'PENDING_FILL',
    fill_date TEXT,
    actual_fill_price REAL,
    fill_gap_pct REAL,
    filled_at_wib TEXT,
    exit_date TEXT,
    exit_price REAL,
    net_return_pct REAL,
    holding_days INTEGER,
    created_at TEXT DEFAULT (datetime('now'))
);
CREATE INDEX IF NOT EXISTS idx_paper_portfolio_status ON paper_portfolio(status, entry_date);
"""

_PAPER_PORTFOLIO_MIGRATION_COLS: list[tuple[str, str]] = [
    ("fill_assumption", "TEXT NOT NULL DEFAULT 'NEXT_OPEN_PLUS_1_TICK'"),
    ("fill_date", "TEXT"),
    ("actual_fill_price", "REAL"),
    ("fill_gap_pct", "REAL"),
    ("filled_at_wib", "TEXT"),
]


def resolve_db_path(db_path: Optional[Path | str] = None) -> Path:
    if db_path is not None:
        return Path(db_path)
    env_path = os.getenv("ALPHA_DB_PATH")
    if env_path:
        return Path(env_path)
    return DEFAULT_DB_PATH


def _file_inode(path: Path) -> int:
    try:
        return int(path.stat().st_ino)
    except OSError:
        return 0


def get_conn(db_path: Optional[Path | str] = None) -> sqlite3.Connection:
    """Return a thread-local SQLite connection configured with WAL, foreign_keys=ON, and 30s busy_timeout.

    Cached by (resolved_path, inode) so replaced/recreated DB files never return stale connections.
    """
    path = resolve_db_path(db_path).resolve()
    resolved = str(path)
    ino = _file_inode(path)

    conns: dict[tuple[str, int], sqlite3.Connection] = getattr(_local, "conns", None)
    if conns is None:
        conns = {}
        _local.conns = conns

    if ino and (resolved, ino) in conns:
        return conns[(resolved, ino)]

    # Close and evict any stale cached connection pointing to an old inode at the same path
    stale_keys = [k for k in list(conns.keys()) if k[0] == resolved and k[1] != ino]
    for k in stale_keys:
        old_conn = conns.pop(k, None)
        if old_conn is not None:
            try:
                old_conn.close()
            except Exception:
                pass

    path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(resolved, timeout=30.0, isolation_level=None)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA busy_timeout=30000")
    conn.execute("PRAGMA journal_mode=WAL")
    conn.execute("PRAGMA synchronous=NORMAL")
    conn.execute("PRAGMA foreign_keys=ON")
    new_ino = _file_inode(path)
    conns[(resolved, new_ino)] = conn
    return conn


def close_thread_conns() -> None:
    conns: dict[tuple[str, int], sqlite3.Connection] = getattr(_local, "conns", None) or {}
    for conn in list(conns.values()):
        try:
            conn.close()
        except Exception:
            pass
    conns.clear()
    sp_depth: dict[int, int] = getattr(_local, "sp_depth", None) or {}
    sp_depth.clear()


def _migrate_signal_log_engine_version(conn: sqlite3.Connection) -> None:
    """Idempotently migrate legacy signal_log to include engine_version and 4-column UNIQUE key."""
    cols = {r["name"] for r in conn.execute("PRAGMA table_info(signal_log)").fetchall()}
    if not cols or "engine_version" in cols:
        return

    conn.executescript(
        """
        PRAGMA foreign_keys=OFF;
        BEGIN IMMEDIATE;
        CREATE TABLE signal_log_new (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            signal_date TEXT NOT NULL,
            ticker TEXT NOT NULL,
            source TEXT NOT NULL DEFAULT 'BACKFILL',
            engine_version TEXT NOT NULL DEFAULT 'v1',
            regime_stock TEXT,
            regime_ihsg TEXT,
            score_raw REAL,
            score_final REAL,
            confidence REAL,
            decision TEXT,
            vetos_active TEXT,
            veto_primary TEXT,
            pillar_scores TEXT,
            active_pillars TEXT,
            entry_ref REAL,
            stop_loss REAL,
            tp1 REAL,
            tp2 REAL,
            net_rr REAL,
            ihsg_ret_20d REAL,
            excess_20d REAL,
            outcome_5d REAL,
            outcome_20d REAL,
            outcome_60d REAL,
            mfe_20d REAL,
            mae_20d REAL,
            entry_hit INTEGER,
            tp1_hit INTEGER,
            sl_hit INTEGER,
            sl_first INTEGER,
            outcome_status TEXT NOT NULL DEFAULT 'PENDING',
            created_at TEXT DEFAULT (datetime('now')),
            UNIQUE(signal_date, ticker, source, engine_version)
        );
        INSERT INTO signal_log_new (
            id, signal_date, ticker, source, engine_version,
            regime_stock, regime_ihsg, score_raw, score_final, confidence, decision,
            vetos_active, veto_primary, pillar_scores, active_pillars,
            entry_ref, stop_loss, tp1, tp2, net_rr,
            ihsg_ret_20d, excess_20d, outcome_5d, outcome_20d, outcome_60d,
            mfe_20d, mae_20d, entry_hit, tp1_hit, sl_hit, sl_first,
            outcome_status, created_at
        )
        SELECT
            id, signal_date, ticker, source, 'v1',
            regime_stock, regime_ihsg, score_raw, score_final, confidence, decision,
            vetos_active, veto_primary, pillar_scores, active_pillars,
            entry_ref, stop_loss, tp1, tp2, net_rr,
            ihsg_ret_20d, excess_20d, outcome_5d, outcome_20d, outcome_60d,
            mfe_20d, mae_20d, entry_hit, tp1_hit, sl_hit, sl_first,
            outcome_status, created_at
        FROM signal_log;
        DROP TABLE signal_log;
        ALTER TABLE signal_log_new RENAME TO signal_log;
        CREATE INDEX IF NOT EXISTS idx_signal_ticker_date ON signal_log(ticker, signal_date);
        CREATE INDEX IF NOT EXISTS idx_signal_decision_date ON signal_log(decision, signal_date);
        CREATE INDEX IF NOT EXISTS idx_signal_outcome_status ON signal_log(outcome_status);
        CREATE INDEX IF NOT EXISTS idx_signal_engine_version ON signal_log(engine_version, source);
        COMMIT;
        PRAGMA foreign_keys=ON;
        """
    )


def init_db(db_path: Optional[Path | str] = None) -> Path:
    path = resolve_db_path(db_path)
    resolved = str(path.resolve())
    ino = _file_inode(path)
    if ino and (resolved, ino) in _initialized_dbs:
        return path
    with _init_lock:
        ino = _file_inode(path)
        if ino and (resolved, ino) in _initialized_dbs:
            return path
        conn = get_conn(path)
        # Check if legacy signal_log exists before running full SCHEMA_SQL
        has_signal_log = conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='signal_log'"
        ).fetchone()
        if has_signal_log:
            _migrate_signal_log_engine_version(conn)
        conn.executescript(SCHEMA_SQL)
        conn.execute("PRAGMA foreign_keys=ON")
        # Safe locked migration for paper_portfolio columns on existing DBs
        with tx(path) as cx:
            pp_cols = {r["name"] for r in cx.execute("PRAGMA table_info(paper_portfolio)").fetchall()}
            if pp_cols:
                for col_name, col_def in _PAPER_PORTFOLIO_MIGRATION_COLS:
                    if col_name not in pp_cols:
                        cx.execute(f"ALTER TABLE paper_portfolio ADD COLUMN {col_name} {col_def}")
        ino = _file_inode(path)
        if ino:
            _initialized_dbs.add((resolved, ino))
    return path


@contextmanager
def tx(db_path: Optional[Path | str] = None) -> Iterator[sqlite3.Connection]:
    """Transaction context manager using BEGIN IMMEDIATE with SAVEPOINT support for nested calls."""
    conn = get_conn(db_path)
    sp_depth: dict[int, int] = getattr(_local, "sp_depth", None)
    if sp_depth is None:
        sp_depth = {}
        _local.sp_depth = sp_depth

    conn_id = id(conn)
    if not conn.in_transaction:
        conn.execute("BEGIN IMMEDIATE")
        try:
            yield conn
            conn.execute("COMMIT")
        except Exception:
            if conn.in_transaction:
                conn.execute("ROLLBACK")
            raise
    else:
        depth = sp_depth.get(conn_id, 0) + 1
        sp_depth[conn_id] = depth
        sp_name = f"alpha_sp_{depth}"
        conn.execute(f"SAVEPOINT {sp_name}")
        try:
            yield conn
            conn.execute(f"RELEASE SAVEPOINT {sp_name}")
        except Exception:
            conn.execute(f"ROLLBACK TO SAVEPOINT {sp_name}")
            conn.execute(f"RELEASE SAVEPOINT {sp_name}")
            raise
        finally:
            sp_depth[conn_id] = max(0, sp_depth.get(conn_id, 1) - 1)
