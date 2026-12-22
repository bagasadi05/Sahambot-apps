#!/usr/bin/env bash
# Local verification & build gate (complete replacement for GitHub Actions CI).
# Usage:
#   ./scripts/verify_all.sh           # Backend compile + frozen-file guard + full backend tests
#   ./scripts/verify_all.sh --android # Also runs ./gradlew testDebugUnitTest
#   ./scripts/verify_all.sh --apk     # Also builds app-debug.apk locally
#   ./scripts/verify_all.sh --all     # Runs backend tests + Android unit/UI tests + debug APK build

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

RUN_ANDROID=false
BUILD_APK=false
for arg in "$@"; do
  case "$arg" in
    --android) RUN_ANDROID=true ;;
    --apk) BUILD_APK=true ;;
    --all) RUN_ANDROID=true; BUILD_APK=true ;;
    *)
      echo "Unknown option: $arg" >&2
      echo "Usage: $0 [--android] [--apk] [--all]" >&2
      exit 2
      ;;
  esac
done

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

if [[ "$RUN_ANDROID" == "true" ]]; then
  echo "==> [Android] Running unit & Compose UI test suite"
  ./gradlew testDebugUnitTest --no-daemon
fi

if [[ "$BUILD_APK" == "true" ]]; then
  echo "==> [APK] Building debug APK locally"
  if [[ ! -f "$ROOT_DIR/debug.keystore" ]]; then
    echo "    Generating local debug.keystore (gitignored)..."
    keytool -genkeypair -v \
      -keystore "$ROOT_DIR/debug.keystore" \
      -storepass android \
      -alias androiddebugkey \
      -keypass android \
      -keyalg RSA \
      -keysize 2048 \
      -validity 10000 \
      -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
  fi
  ./gradlew assembleDebug --no-daemon
  APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
  if [[ -f "$APK_PATH" ]]; then
    ls -lh "$APK_PATH"
  fi
fi

echo "ALL CHECKS PASSED."
