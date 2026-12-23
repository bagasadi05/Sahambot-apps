#!/usr/bin/env bash
# Local verification & build gate for SahamBot Lite (PWA + Capacitor Android APK).
# Usage:
#   ./scripts/verify_lite.sh         # Frozen guard + svelte-check + Vitest + PWA production build
#   ./scripts/verify_lite.sh --apk   # Also syncs Capacitor & builds sahambot-lite debug APK locally

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LITE_DIR="$ROOT_DIR/web-lite"
BUILD_APK=false

for arg in "$@"; do
  case "$arg" in
    --apk) BUILD_APK=true ;;
    *)
      echo "Usage: $0 [--apk]" >&2
      exit 2
      ;;
  esac
done

echo "==> [1/4] Checking frozen backend files untouched"
for f in "backend/providers.py" "backend/alpha/eval_live_v1.py" "backend/requirements.txt"; do
  if ! git -C "$ROOT_DIR" diff --quiet origin/main -- "$f" 2>/dev/null; then
    echo "ERROR: Frozen file modified: $f" >&2
    exit 1
  fi
done
echo "    OK: Frozen files untouched."

echo "==> [2/4] TypeScript & Svelte 5 static check"
(cd "$LITE_DIR" && npm run check)

echo "==> [3/4] Running Vitest unit tests"
(cd "$LITE_DIR" && npm test)

echo "==> [4/4] Building SahamBot Lite PWA bundle & syncing backend/static_lite"
(cd "$LITE_DIR" && npm run build)
rm -rf "$ROOT_DIR/backend/static_lite"
cp -R "$LITE_DIR/dist" "$ROOT_DIR/backend/static_lite"
du -sh "$LITE_DIR/dist" "$ROOT_DIR/backend/static_lite"

if [[ "$BUILD_APK" == "true" ]]; then
  echo "==> [APK] Syncing Capacitor Android project & assembling debug APK"
  (cd "$LITE_DIR" && npx cap sync android)
  (cd "$LITE_DIR/android" && ./gradlew assembleDebug --no-daemon)
  APK_PATH="$LITE_DIR/android/app/build/outputs/apk/debug/app-debug.apk"
  if [[ -f "$APK_PATH" ]]; then
    ls -lh "$APK_PATH"
  fi
fi

echo "SAHAMBOT LITE CHECKS PASSED."
