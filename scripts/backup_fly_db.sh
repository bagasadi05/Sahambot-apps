#!/usr/bin/env bash
# Download WAL-consistent gzipped SQLite backups from Fly.io /admin/backup-db.
# Requires SAHAMBOT_ADMIN_API_KEY (or SAHAMBOT_API_KEY) in environment.
#
# Usage:
#   ./scripts/backup_fly_db.sh [output_dir]

set -euo pipefail

BASE_URL="${SAHAMBOT_BACKEND_URL:-https://sahambot-apps.fly.dev}"
ADMIN_KEY="${SAHAMBOT_ADMIN_API_KEY:-${SAHAMBOT_API_KEY:-}}"
if [[ -z "$ADMIN_KEY" ]]; then
  echo "ERROR: Set SAHAMBOT_ADMIN_API_KEY or SAHAMBOT_API_KEY in environment." >&2
  exit 1
fi

TODAY="$(TZ=Asia/Jakarta date +%Y-%m-%d)"
OUT_DIR="${1:-./backups/${TODAY}}"
mkdir -p "$OUT_DIR"

for db in alpha tracker ohlcv_backup; do
  TARGET="${OUT_DIR}/sahambot-${db}-${TODAY}.db.gz"
  HTTP_CODE=$(curl -sS -w "%{http_code}" \
    -H "X-Admin-Key: ${ADMIN_KEY}" \
    -H "X-API-Key: ${SAHAMBOT_API_KEY:-${ADMIN_KEY}}" \
    -o "$TARGET" "${BASE_URL}/admin/backup-db?name=${db}")
  if [[ "$HTTP_CODE" == "200" ]]; then
    SIZE=$(du -h "$TARGET" | cut -f1)
    echo "OK: ${db} -> ${TARGET} (${SIZE})"
  elif [[ "$HTTP_CODE" == "404" ]]; then
    rm -f "$TARGET"
    echo "SKIP: ${db} belum ada di server (404)."
  else
    rm -f "$TARGET"
    echo "ERROR: backup ${db} gagal (HTTP ${HTTP_CODE})." >&2
    exit 1
  fi
done
