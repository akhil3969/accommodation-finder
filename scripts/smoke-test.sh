#!/usr/bin/env bash
# ---------------------------------------------------------------------------
#  Checks in a few seconds that a running site works. It only reads, so it is
#  safe on production. deploy.sh runs it after every deploy, and the Uptime
#  workflow runs it on a schedule.
#
#    scripts/smoke-test.sh https://example.com
#    INSECURE=1 scripts/smoke-test.sh https://localhost   # self-signed certificate
# ---------------------------------------------------------------------------
set -uo pipefail

site="${1:?usage: smoke-test.sh <site url>}"
site="${site%/}"
curl_cmd=(curl --silent --show-error --max-time 15)
[[ "${INSECURE:-0}" == 1 ]] && curl_cmd+=(--insecure)
failures=0

check() { # name, path, expected status, text the answer must contain
  local answer status
  answer="$("${curl_cmd[@]}" --include --write-out '\n%{http_code}' "$site$2")"
  status="${answer##*$'\n'}"
  if [[ "$status" == "$3" && "${answer,,}" == *"${4,,}"* ]]; then
    echo "ok    $1"
  else
    echo "FAIL  $1: got $status, expected $3 containing \"$4\""
    failures=$((failures + 1))
  fi
}

check 'home page'                  /                   200 '<div id="root">'
check 'page tags for search'       /guides             200 'og:title'
check 'security headers'           /                   200 'content-security-policy:'
check 'API and database'           '/api/rooms?size=1' 200 '"totalElements"'
check 'health'                     /actuator/health    200 '"UP"'
check 'private data needs sign-in' /api/bookings/mine  401 ''
check 'missing listing'            /api/rooms/999999999 404 ''
check 'robots.txt'                 /robots.txt         200 'user-agent'
check 'sitemap'                    /sitemap.xml        200 '<urlset'

if [[ "$site" == https://* ]]; then
  redirect="$("${curl_cmd[@]}" --output /dev/null --write-out '%{redirect_url}' "http://${site#https://}/")"
  if [[ "$redirect" == https://* ]]; then echo 'ok    http goes to https'
  else echo 'FAIL  http does not go to https'; failures=$((failures + 1)); fi

  if [[ "${INSECURE:-0}" != 1 ]]; then
    host="${site#https://}"
    if echo | openssl s_client -connect "$host:443" -servername "$host" 2>/dev/null \
        | openssl x509 -noout -checkend $((14 * 86400)) >/dev/null; then
      echo 'ok    certificate valid for 14 more days'
    else
      echo 'FAIL  certificate expires within 14 days'; failures=$((failures + 1))
    fi
  fi
fi

if [[ "$failures" -gt 0 ]]; then echo "$failures check(s) failed on $site"; exit 1; fi
echo "All checks passed on $site"
