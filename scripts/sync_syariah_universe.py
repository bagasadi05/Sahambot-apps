#!/usr/bin/env python3
"""Sync IDX Syariah (DES OJK / ISSI) ticker flags in `backend/idx_universe.py`.

Zero-touch on frozen `backend/providers.py`. Preserves ordering, metadata, and comments
in `backend/idx_universe.py` while updating `isSyariah` flags (and optionally appending
new liquid Syariah tickers with sector/board metadata).

Examples:
  # Dry-run diff from a downloaded OJK DES / IDX ISSI CSV or newline text file:
  python3 scripts/sync_syariah_universe.py --source-file /path/to/des_ojk.csv

  # Apply update to backend/idx_universe.py:
  python3 scripts/sync_syariah_universe.py --source-file /path/to/des_ojk.csv --apply

  # Parse JSON array or {"tickers": [...]} file:
  python3 scripts/sync_syariah_universe.py --source-file /path/to/issi.json --apply
"""

from __future__ import annotations

import argparse
import csv
import json
import re
import sys
from pathlib import Path
from typing import Any, Iterable, Set

_TICKER_RE = re.compile(r"^[A-Z]{4}$")
_ENTRY_RE = re.compile(
    r'^(?P<prefix>\s*"(?P<ticker>[A-Z0-9]{4})"\s*:\s*\{.*?"isSyariah"\s*:\s*)(?P<val>True|False)(?P<suffix>\s*\},?\s*)$'
)
_HEADER_COUNT_RE = re.compile(r"Contains\s+\d+\s+Syariah\s+\(DES OJK / ISSI / JII\)\s+and\s+\d+\s+Non-Syariah")

DEFAULT_UNIVERSE_PATH = Path(__file__).resolve().parent.parent / "backend" / "idx_universe.py"


def normalize_ticker_code(raw: str) -> str:
    cleaned = (raw or "").strip().upper()
    if cleaned.endswith(".JK"):
        cleaned = cleaned[:-3]
    return cleaned


def load_syariah_tickers_from_file(source_path: Path | str) -> Set[str]:
    """Load 4-letter IDX Syariah ticker symbols from CSV, JSON, or plain-text file."""
    path = Path(source_path)
    if not path.is_file():
        raise FileNotFoundError(f"File sumber DES/ISSI tidak ditemukan: {path}")
    text = path.read_text(encoding="utf-8-sig").strip()
    if not text:
        return set()

    tickers: Set[str] = set()
    suffix = path.suffix.lower()

    if suffix == ".json" or text.startswith("[") or text.startswith("{"):
        data = json.loads(text)
        items: Iterable[Any]
        if isinstance(data, list):
            items = data
        elif isinstance(data, dict):
            for key in ("tickers", "data", "items", "syariah", "constituents", "Records"):
                if isinstance(data.get(key), list):
                    items = data[key]
                    break
            else:
                items = list(data.keys())
        else:
            items = []
        for item in items:
            if isinstance(item, str):
                code = normalize_ticker_code(item)
                if _TICKER_RE.match(code):
                    tickers.add(code)
            elif isinstance(item, dict):
                for col in ("ticker", "code", "Kode", "kode", "KodeEmiten", "symbol", "Symbol"):
                    val = item.get(col)
                    if isinstance(val, str):
                        code = normalize_ticker_code(val)
                        if _TICKER_RE.match(code):
                            tickers.add(code)
                            break
        return tickers

    if suffix in {".csv", ".tsv"} or "," in text or ";" in text:
        delimiter = "\t" if suffix == ".tsv" else (";" if text.count(";") > text.count(",") else ",")
        reader = csv.reader(text.splitlines(), delimiter=delimiter)
        rows = list(reader)
        if rows:
            header_idx = None
            first = [c.strip().lower() for c in rows[0]]
            for i, col in enumerate(first):
                if col in {"kode", "code", "ticker", "symbol", "kode emiten", "kode_emiten", "emiten"}:
                    header_idx = i
                    break
            data_rows = rows[1:] if header_idx is not None else rows
            for row in data_rows:
                if not row:
                    continue
                if header_idx is not None and header_idx < len(row):
                    code = normalize_ticker_code(row[header_idx])
                    if _TICKER_RE.match(code):
                        tickers.add(code)
                        continue
                for cell in row:
                    code = normalize_ticker_code(cell)
                    if _TICKER_RE.match(code):
                        tickers.add(code)
                        break
        return tickers

    for line in text.splitlines():
        for token in re.split(r"[\s,;]+", line.strip()):
            code = normalize_ticker_code(token)
            if _TICKER_RE.match(code):
                tickers.add(code)
    return tickers


def sync_idx_universe_file(
    syariah_tickers: Set[str],
    *,
    universe_path: Path | str = DEFAULT_UNIVERSE_PATH,
    apply: bool = False,
) -> dict[str, Any]:
    """Diff (and optionally update) `isSyariah` flags in `backend/idx_universe.py`."""
    path = Path(universe_path)
    original = path.read_text(encoding="utf-8")
    lines = original.splitlines(keepends=True)

    normalized_set = {normalize_ticker_code(t) for t in syariah_tickers if _TICKER_RE.match(normalize_ticker_code(t))}
    promoted_to_syariah: list[str] = []
    demoted_non_syariah: list[str] = []
    known_tickers: Set[str] = set()
    total_syariah_after = 0
    total_non_syariah_after = 0
    new_lines: list[str] = []

    for line in lines:
        stripped = line.rstrip("\r\n")
        eol = line[len(stripped) :]
        m = _ENTRY_RE.match(stripped)
        if not m:
            new_lines.append(line)
            continue
        tk = m.group("ticker")
        known_tickers.add(tk)
        old_flag = m.group("val") == "True"
        new_flag = tk in normalized_set
        if new_flag:
            total_syariah_after += 1
        else:
            total_non_syariah_after += 1
        if old_flag != new_flag:
            if new_flag:
                promoted_to_syariah.append(tk)
            else:
                demoted_non_syariah.append(tk)
            new_val = "True" if new_flag else "False"
            new_lines.append(f"{m.group('prefix')}{new_val}{m.group('suffix')}{eol}")
        else:
            new_lines.append(line)

    updated_text = "".join(new_lines)
    updated_text = _HEADER_COUNT_RE.sub(
        f"Contains {total_syariah_after} Syariah (DES OJK / ISSI / JII) and {total_non_syariah_after} Non-Syariah",
        updated_text,
        count=1,
    )

    untracked_in_universe = sorted(normalized_set - known_tickers)
    changed = updated_text != original
    if apply and changed:
        path.write_text(updated_text, encoding="utf-8")

    return {
        "status": "APPLIED" if (apply and changed) else ("NO_CHANGES" if not changed else "DRY_RUN"),
        "universePath": str(path),
        "knownUniverseCount": len(known_tickers),
        "sourceSyariahCount": len(normalized_set),
        "syariahCountAfter": total_syariah_after,
        "nonSyariahCountAfter": total_non_syariah_after,
        "promotedToSyariah": sorted(promoted_to_syariah),
        "demotedToNonSyariah": sorted(demoted_non_syariah),
        "untrackedSyariahSample": untracked_in_universe[:30],
        "untrackedSyariahTotal": len(untracked_in_universe),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Sync DES OJK / ISSI Syariah flags in backend/idx_universe.py")
    parser.add_argument("--source-file", required=True, help="Path to DES OJK / ISSI CSV, JSON, or TXT file")
    parser.add_argument("--universe-path", default=str(DEFAULT_UNIVERSE_PATH), help="Path to backend/idx_universe.py")
    parser.add_argument("--apply", action="store_true", help="Write changes to backend/idx_universe.py (default: dry-run)")
    args = parser.parse_args()

    try:
        syariah = load_syariah_tickers_from_file(args.source_file)
        if not syariah:
            print("ERROR: Tidak ada kode emiten 4 huruf yang ditemukan di file sumber.", file=sys.stderr)
            sys.exit(1)
        report = sync_idx_universe_file(syariah, universe_path=args.universe_path, apply=args.apply)
        print(json.dumps(report, ensure_ascii=False, indent=2))
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
