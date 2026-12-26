#!/usr/bin/env bash
# ---------------------------------------------------------------------------
#  Puts a version live, on the server that runs deploy/docker-compose.yml.
#
#    scripts/deploy.sh <version>    a commit id that CI has published images for
#    scripts/deploy.sh --rollback   back to the version that ran before this one
#
#  Backs up first, then checks the new version with smoke-test.sh. When a check
#  fails, the previous version is put back.
#
#  A rollback changes the code, not the database. That works as long as migrations
#  only add things. docs/OPERATIONS.md covers the case where they did not.
# ---------------------------------------------------------------------------
set -euo pipefail
cd "$(dirname "$0")/.."

[[ -f deploy/.env ]] || { echo 'deploy: copy deploy/.env.example to deploy/.env and fill it in' >&2; exit 1; }
mkdir -p backups deploy/.state
current="$(cat deploy/.state/current 2>/dev/null || true)"
previous="$(cat deploy/.state/previous 2>/dev/null || true)"

version="${1:?usage: deploy.sh <version> | --rollback}"
if [[ "$version" == --rollback ]]; then
  version="${previous:?deploy: there is no earlier version to go back to}"
fi

compose() { VERSION="$1" docker compose --project-directory deploy "${@:2}"; }
site="$(sed -n 's/^SITE_ADDRESS=//p' deploy/.env)"
[[ "$site" == localhost ]] && export INSECURE=1

start_and_check() {
  compose "$1" up --detach --wait --wait-timeout 180 || return 1
  for attempt in 1 2 3 4 5 6; do   # a first certificate can take a little while
    bash scripts/smoke-test.sh "https://$site" && return 0
    [[ "$attempt" == 6 ]] || sleep 5
  done
  return 1
}

# Images that are already on this server are used as they are.
for part in backend frontend; do
  image="$(sed -n 's/^IMAGE_PREFIX=//p' deploy/.env)-$part:$version"
  docker image inspect "$image" >/dev/null 2>&1 || docker pull "$image"
done

if [[ -n "$current" ]]; then
  echo "Backing up before replacing $current"
  compose "$current" exec -T backup bash /scripts/backup-db.sh /backups
fi

echo "Starting $version"
if start_and_check "$version"; then
  if [[ "$version" != "$current" ]]; then
    echo "$current" > deploy/.state/previous
    echo "$version" > deploy/.state/current
  fi
  echo "deploy: $version is live"
  exit 0
fi

compose "$version" logs --tail 50 backend >&2 || true
if [[ -z "$current" || "$version" == "$current" ]]; then
  echo "deploy: $version FAILED and there is no other version to put back" >&2
  exit 1
fi
echo "deploy: $version FAILED, putting $current back" >&2
start_and_check "$current" && echo "deploy: $current is live again" >&2
exit 1
