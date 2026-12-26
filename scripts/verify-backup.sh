#!/usr/bin/env bash
# ---------------------------------------------------------------------------
#  Proves that the newest backup can be used: restores it into a throwaway
#  database, starts the current version of the app on it, and compares it with the
#  live site. Never writes to the live database. Run it on the server every month.
#
#    scripts/verify-backup.sh [backup.sql.gz]
# ---------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")/.."

backup="${1:-$(ls -t backups/*.sql.gz | head -n 1)}"
photos="${backup%.sql.gz}.photos.tar.gz"
version="$(cat deploy/.state/current)"
prefix="$(sed -n 's/^IMAGE_PREFIX=//p' deploy/.env)"
drill="accomfinder-verify-$$"
cleanup() {
  docker rm --force --volumes "$drill-db" "$drill-app" >/dev/null 2>&1 || true
  docker network rm "$drill" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "Restoring $backup"
docker network create "$drill" >/dev/null
docker run --detach --name "$drill-db" --network "$drill" --env MYSQL_ROOT_PASSWORD=throwaway \
  --volume "$PWD/scripts:/scripts:ro" --volume "$PWD/backups:/backups:ro" mysql:8.0 >/dev/null
in_drill() { docker exec --env DB_USER=root --env DB_PASSWORD=throwaway --env DB_NAME=restored --env MYSQL_PWD=throwaway "$drill-db" "$@"; }
for attempt in $(seq 60); do
  in_drill mysqladmin ping -h 127.0.0.1 --silent >/dev/null 2>&1 && break
  [[ "$attempt" == 60 ]] && { echo 'verify-backup: MySQL did not start' >&2; exit 1; }
  sleep 1
done
in_drill bash /scripts/restore-db.sh "/backups/$(basename "$backup")"

echo "Starting $version on the restored database"
docker run --detach --name "$drill-app" --network "$drill" \
  --env SPRING_PROFILES_ACTIVE=prod --env DB_USER=root --env DB_PASSWORD=throwaway \
  --env "DATABASE_URL=jdbc:mysql://$drill-db:3306/restored?serverTimezone=UTC&allowPublicKeyRetrieval=true&useSSL=false" \
  --env JWT_SECRET="$(openssl rand -hex 32)" "$prefix-backend:$version" >/dev/null
rooms() { # container -> what its room search answers
  docker exec "$1" bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /api/rooms?size=1 HTTP/1.0\r\n\r\n" >&3 && cat <&3' \
    2>/dev/null | sed -n 's/.*"totalElements":\([0-9]*\).*/\1/p'
}
for attempt in $(seq 90); do
  restored="$(rooms "$drill-app" || true)"
  [[ -n "$restored" ]] && break
  sleep 1
done
[[ -n "$restored" ]] || { docker logs --tail 30 "$drill-app" >&2; echo 'verify-backup: the app did not start on the backup' >&2; exit 1; }

live="$(rooms "$(VERSION="$version" docker compose --project-directory deploy ps --quiet backend)" || true)"
users="$(in_drill mysql -h 127.0.0.1 -uroot -N restored -e 'SELECT COUNT(*) FROM users')"
photo_count="$([[ -f "$photos" ]] && tar -tzf "$photos" | grep -c '\.jpg$' || true)"
echo "Restored: $restored listings, $users accounts, ${photo_count:-0} photo files. Live now: ${live:-not running}."
echo 'PASS: the app runs on the restored backup'
