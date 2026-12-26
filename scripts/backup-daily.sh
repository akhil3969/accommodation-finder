#!/usr/bin/env bash
# Runs in the "backup" container of deploy/docker-compose.yml: one backup now, then one a day.
set -uo pipefail

while true; do
  if ! bash "$(dirname "$0")/backup-db.sh" /backups; then
    echo "backup-daily: BACKUP FAILED" >&2
    if [[ -n "${ALERT_WEBHOOK_URL:-}" ]]; then
      # Slack reads "text", Discord reads "content".
      message="AccomFinder: today's database backup failed. See: docker logs accomfinder-backup-1"
      curl --silent --show-error --max-time 10 --header 'Content-Type: application/json' \
        --data "{\"text\":\"$message\",\"content\":\"$message\"}" "$ALERT_WEBHOOK_URL"
    fi
  fi
  sleep 86400 & wait $!   # "wait" lets the container stop at once
done
