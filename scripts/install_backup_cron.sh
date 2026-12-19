#!/usr/bin/env bash
# Idempotently install a daily cron job (18:30 WIB / 11:30 UTC Mon-Fri) for off-site
# Fly.io SQLite backup using scripts/backup_fly_db.sh.
#
# Usage:
#   ./scripts/install_backup_cron.sh [env_file] [backup_root_dir]
# Example:
#   ./scripts/install_backup_cron.sh ~/.config/sahambot-backup.env ~/sahambot-backups

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="${1:-${HOME}/.config/sahambot-backup.env}"
BACKUP_ROOT="${2:-${HOME}/sahambot-backups}"
LOG_FILE="${BACKUP_ROOT}/backup.log"
CRON_TAG="# sahambot-fly-offsite-backup"

mkdir -p "$BACKUP_ROOT"

if [[ ! -f "$ENV_FILE" ]]; then
  mkdir -p "$(dirname "$ENV_FILE")"
  cat > "$ENV_FILE" <<'EOF'
# Isi kredensial backup SahamBot (chmod 600)
SAHAMBOT_BACKEND_URL=https://sahambot-apps.fly.dev
SAHAMBOT_ADMIN_API_KEY=
SAHAMBOT_API_KEY=
BACKUP_RETENTION_DAYS=30
# Opsional off-site mirror (pilih salah satu):
# BACKUP_RCLONE_REMOTE=gdrive:SahamBotBackups
# BACKUP_S3_URI=s3://sahambot-backups/fly
# BACKUP_S3_ENDPOINT=https://<account-id>.r2.cloudflarestorage.com
EOF
  chmod 600 "$ENV_FILE"
  echo "Template env dibuat di ${ENV_FILE} (chmod 600). Isi SAHAMBOT_ADMIN_API_KEY terlebih dahulu."
fi

CRON_CMD="30 11 * * 1-5 bash -lc 'set -a && source \"${ENV_FILE}\" && set +a && \"${REPO_ROOT}/scripts/backup_fly_db.sh\" \"${BACKUP_ROOT}\"' >> \"${LOG_FILE}\" 2>&1 ${CRON_TAG}"

if ! command -v crontab >/dev/null 2>&1; then
  echo "Perintah 'crontab' tidak tersedia di host ini. Tambahkan baris berikut secara manual:"
  echo "$CRON_CMD"
  exit 0
fi

EXISTING="$(crontab -l 2>/dev/null | grep -vF "$CRON_TAG" || true)"
printf "%s\n%s\n" "$EXISTING" "$CRON_CMD" | sed '/^[[:space:]]*$/d' | crontab -
echo "OK: Jadwal cron backup harian (Senin-Jumat 18:30 WIB / 11:30 UTC) terpasang."
echo "Log: ${LOG_FILE}"
