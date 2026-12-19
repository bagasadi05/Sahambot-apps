#!/usr/bin/env bash
# Download WAL-consistent gzipped SQLite backups from Fly.io /admin/backup-db,
# verify gzip integrity, generate SHA256SUMS, prune old backups, and optionally
# mirror off-site via rclone (Google Drive / Cloudflare R2 / S3) or aws CLI.
#
# Required env:
#   SAHAMBOT_ADMIN_API_KEY (or SAHAMBOT_API_KEY)
# Optional env:
#   SAHAMBOT_BACKEND_URL   (default: https://sahambot-apps.fly.dev)
#   BACKUP_RETENTION_DAYS  (default: 30)
#   BACKUP_RCLONE_REMOTE   (e.g. gdrive:SahamBotBackups or r2:sahambot-backups)
#   BACKUP_S3_URI          (e.g. s3://sahambot-backups/fly)
#   BACKUP_S3_ENDPOINT     (optional custom endpoint for Cloudflare R2)
#
# Usage:
#   ./scripts/backup_fly_db.sh [output_root_dir]

set -euo pipefail

BASE_URL="${SAHAMBOT_BACKEND_URL:-https://sahambot-apps.fly.dev}"
ADMIN_KEY="${SAHAMBOT_ADMIN_API_KEY:-${SAHAMBOT_API_KEY:-}}"
RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-30}"

if [[ -z "$ADMIN_KEY" ]]; then
  echo "ERROR: Set SAHAMBOT_ADMIN_API_KEY or SAHAMBOT_API_KEY in environment." >&2
  exit 1
fi

TODAY="$(TZ=Asia/Jakarta date +%Y-%m-%d)"
BACKUP_ROOT="${1:-./backups}"
OUT_DIR="${BACKUP_ROOT}/${TODAY}"
mkdir -p "$OUT_DIR"

DOWNLOADED=0
for db in alpha tracker ohlcv_backup; do
  TARGET="${OUT_DIR}/sahambot-${db}-${TODAY}.db.gz"
  HTTP_CODE=$(curl -sS --max-time 180 -w "%{http_code}" \
    -H "X-Admin-Key: ${ADMIN_KEY}" \
    -H "X-API-Key: ${SAHAMBOT_API_KEY:-${ADMIN_KEY}}" \
    -o "$TARGET" "${BASE_URL}/admin/backup-db?name=${db}")
  if [[ "$HTTP_CODE" == "200" ]]; then
    if ! gzip -t "$TARGET" 2>/dev/null; then
      rm -f "$TARGET"
      echo "ERROR: backup ${db} gagal verifikasi gzip integrity." >&2
      exit 1
    fi
    SIZE=$(du -h "$TARGET" | cut -f1)
    echo "OK: ${db} -> ${TARGET} (${SIZE}, gzip verified)"
    DOWNLOADED=$((DOWNLOADED + 1))
  elif [[ "$HTTP_CODE" == "404" ]]; then
    rm -f "$TARGET"
    echo "SKIP: ${db} belum ada di server (404)."
  else
    rm -f "$TARGET"
    echo "ERROR: backup ${db} gagal (HTTP ${HTTP_CODE})." >&2
    exit 1
  fi
done

if [[ "$DOWNLOADED" -gt 0 ]]; then
  (cd "$OUT_DIR" && sha256sum sahambot-*.db.gz > SHA256SUMS)
  echo "CHECKSUM: ${OUT_DIR}/SHA256SUMS diperbarui (${DOWNLOADED} file)."
fi

# Off-site mirror via rclone (Google Drive / Cloudflare R2 / Backblaze B2)
if [[ -n "${BACKUP_RCLONE_REMOTE:-}" ]]; then
  if command -v rclone >/dev/null 2>&1; then
    echo "SYNC (rclone): ${OUT_DIR} -> ${BACKUP_RCLONE_REMOTE}/${TODAY}"
    rclone copy "$OUT_DIR" "${BACKUP_RCLONE_REMOTE%/}/${TODAY}" --checksum --transfers 2
    echo "OK: rclone mirror selesai."
  else
    echo "WARN: BACKUP_RCLONE_REMOTE diatur tetapi perintah 'rclone' tidak ditemukan." >&2
  fi
fi

# Off-site mirror via AWS CLI (S3 / Cloudflare R2)
if [[ -n "${BACKUP_S3_URI:-}" ]]; then
  if command -v aws >/dev/null 2>&1; then
    AWS_EXTRA=()
    if [[ -n "${BACKUP_S3_ENDPOINT:-}" ]]; then
      AWS_EXTRA+=(--endpoint-url "$BACKUP_S3_ENDPOINT")
    fi
    echo "SYNC (s3): ${OUT_DIR} -> ${BACKUP_S3_URI%/}/${TODAY}/"
    aws s3 cp "$OUT_DIR" "${BACKUP_S3_URI%/}/${TODAY}/" --recursive "${AWS_EXTRA[@]}"
    echo "OK: S3/R2 mirror selesai."
  else
    echo "WARN: BACKUP_S3_URI diatur tetapi perintah 'aws' tidak ditemukan." >&2
  fi
fi

# Local retention pruning (only remove YYYY-MM-DD sibling dirs older than BACKUP_RETENTION_DAYS)
if [[ "$RETENTION_DAYS" =~ ^[0-9]+$ ]] && [[ "$RETENTION_DAYS" -gt 0 ]]; then
  find "$BACKUP_ROOT" -mindepth 1 -maxdepth 1 -type d -regextype posix-extended \
    -regex '.*/[0-9]{4}-[0-9]{2}-[0-9]{2}$' -mtime +"$RETENTION_DAYS" -exec rm -rf {} + 2>/dev/null || true
fi
