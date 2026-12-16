#!/usr/bin/env bash
# Local verification gate (replacement for GitHub Actions CI).
# Usage:
#   ./scripts/verify_all.sh           # Backend compile + frozen-file guard + full backend tests
#   ./scripts/verify_all.sh --android # Also runs ./gradlew testDebugUnitTest

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

PYTHON_BIN="${PYTHON_BIN:-/home/antigravity/.venv-sahambot/bin/python}"
if [[ ! -x "$PYTHON_BIN" ]]; then
  PYTHON_BIN="$(command -v python3)"
fi

echo "==> [1/3] Checking frozen engine files untouched against origin/main"
FROZEN_FILES=(
  "backend/providers.py"
  "backend/alpha/eval_live_v1.py"
  "backend/requirements.txt"
)
for f in "${FROZEN_FILES[@]}"; do
  if ! git diff --quiet origin/main -- "$f" 2>/dev/null; then
    echo "ERROR: Frozen file modified: $f" >&2
    exit 1
  fi
done
echo "    OK: Frozen files untouched."

echo "==> [2/3] Python syntax compile check"
"$PYTHON_BIN" -m compileall -q backend/alpha backend/routers backend/main.py
echo "    OK: Python syntax clean."

echo "==> [3/3] Running full backend test suite"
(cd backend && "$PYTHON_BIN" -m unittest discover -s . -p "test_*.py")

if [[ "${1:-}" == "--android" ]]; then
  echo "==> [4/4] Running Android unit tests"
  ./gradlew testDebugUnitTest --no-daemon
fi

echo "ALL CHECKS PASSED."
