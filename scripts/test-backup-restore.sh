#!/usr/bin/env bash
# Isolated recovery drill. Never connects to an existing database.
set -euo pipefail
project_root="$(cd "$(dirname "$0")/.." && pwd)"
scratch="$(mktemp -d)"
container="accomfinder-restore-drill-$$"
cleanup() {
  docker rm -f "$container" >/dev/null 2>&1 || true
  rm -rf "$scratch"
}
trap cleanup EXIT
export DB_HOST=127.0.0.1 DB_USER=root DB_PASSWORD=isolated-drill-only
export MYSQL_PWD="$DB_PASSWORD"
docker run --detach --rm --name "$container" \
  --env MYSQL_ROOT_PASSWORD="$DB_PASSWORD" --publish 127.0.0.1::3306 mysql:8.0 >/dev/null
export DB_PORT
DB_PORT="$(docker port "$container" 3306/tcp)"
DB_PORT="${DB_PORT##*:}"
ready=false
for attempt in $(seq 1 40); do
  if mysql --host="$DB_HOST" --port="$DB_PORT" --user=root -e 'SELECT 1' >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 1
done
if [[ "$ready" != true ]]; then echo 'MySQL did not become ready' >&2; exit 1; fi
mysql_cmd=(mysql --host="$DB_HOST" --port="$DB_PORT" --user=root)
"${mysql_cmd[@]}" -e 'CREATE DATABASE drill'
# The space makes V1 sort before V1_1, the order Flyway runs them in.
find "$project_root/backend/src/main/resources/db/migration" -name 'V*.sql' | sed 's/__/ __/' | sort -V | sed 's/ __/__/' | xargs cat | "${mysql_cmd[@]}" drill
"${mysql_cmd[@]}" drill -e "INSERT INTO users (name,email,password,role,verification_status)
  VALUES ('Restore Test','restore@example.test','not-a-login-hash','TENANT','NOT_SUBMITTED')"
backup="$(DB_NAME=drill bash "$project_root/scripts/backup-db.sh" "$scratch")"
DB_NAME=drill_restored bash "$project_root/scripts/restore-db.sh" "$backup"
email="$("${mysql_cmd[@]}" --skip-column-names drill_restored -e 'SELECT email FROM users')"
[[ "$email" == restore@example.test ]]
source_tables="$("${mysql_cmd[@]}" -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='drill'")"
restored_tables="$("${mysql_cmd[@]}" -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='drill_restored'")"
[[ "$source_tables" == "$restored_tables" ]]
if DB_NAME=drill_restored bash "$project_root/scripts/restore-db.sh" "$backup"; then
  echo 'Restore incorrectly allowed a populated target' >&2
  exit 1
fi
echo "PASS: backup restored $restored_tables tables and the expected user; populated target refused"
