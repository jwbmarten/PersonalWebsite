#!/usr/bin/env bash
# Read-only check that a running site blocks Memorycard's internal API at Caddy
# (memorycard-design.md §8; docs/release-runbook.md). Use it against the live Caddy on the Pi and
# through the public hostname after every Caddy, API or tunnel change, and after any rollback.
#
#   bash scripts/check-internal-block-live.sh http://localhost:8088
#   bash scripts/check-internal-block-live.sh https://example.com
#
# Sends GET requests only, never a token or any credential, and never writes anything (no
# /api/track). Every internal path variant must answer 404 with Caddy's empty body. A 404 with a
# JSON body means the request reached the API and only the API's own guard refused it: the Caddy
# block is missing, so that is a failure too. It also checks that /api/games is proxied with
# Cache-Control: no-store and reports Cloudflare's cache status when present.
#
# This proves what the site answers, not which Caddyfile is loaded. To check the loaded file
# itself, copy it out of the running container and run check-caddy-internal-block.sh with
# CADDYFILE pointing at the copy (see the release runbook).
set -uo pipefail

if [[ $# -ne 1 || $1 != http*://* ]]; then
  echo 'Usage: bash scripts/check-internal-block-live.sh BASE_URL   (for example http://localhost:8088)' >&2
  exit 2
fi
base=${1%/}

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
failures=0

# fetch PATH: status code in $code, headers in $tmp/headers, body in $tmp/body.
fetch() {
  code=$(curl -sS --path-as-is --max-time 15 -D "$tmp/headers" -o "$tmp/body" -w '%{http_code}' \
    -H 'Cache-Control: no-cache' "$base$1") || code=error
}

header() {  # header NAME: the value of the last NAME header (case-insensitive), without CR.
  grep -i "^$1:" "$tmp/headers" | tail -n1 | cut -d: -f2- | tr -d '\r' | sed 's/^ *//'
}

echo "Internal API block ($base):"
for path in /api/internal /api/internal/ /api/internal/memorycard/messages /api/internal/memorycard/status \
            /api//internal/memorycard/messages /api/./internal/memorycard/messages \
            /api/x/../internal/memorycard/messages /api/%69nternal/memorycard/messages \
            /api/INTERNAL/memorycard/messages /api/Internal/memorycard/messages \
            /api/internal%2Fmemorycard%2Fmessages "/api/internal;x/memorycard/messages" \
            "/api/internal/memorycard/messages?x=1" /api/internal/memorycard/recaps/2026-11-28/claim \
            /api/internal/memorycard/stats/maptap/leaderboard; do
  fetch "$path"
  if [[ $code == error ]]; then
    printf '  FAIL  %-50s request failed\n' "$path"; failures=$((failures + 1))
  elif [[ $code != 404 ]]; then
    printf '  FAIL  %-50s HTTP %s, expected 404\n' "$path" "$code"; failures=$((failures + 1))
  elif grep -q '"status"' "$tmp/body"; then
    printf '  FAIL  %-50s 404 from the API, not Caddy: the Caddy block is missing\n' "$path"
    failures=$((failures + 1))
  elif [[ -s $tmp/body ]]; then
    printf '  FAIL  %-50s 404 with an unexpected body (expected Caddy'\''s empty 404)\n' "$path"
    failures=$((failures + 1))
  else
    printf '  ok    %-50s 404 (empty: blocked by Caddy)\n' "$path"
  fi
done

echo 'Public games API:'
fetch /api/games
cache=$(header cache-control)
cf=$(header cf-cache-status)
if [[ $code != 200 ]]; then
  printf '  FAIL  %-50s HTTP %s, expected 200\n' /api/games "$code"; failures=$((failures + 1))
elif [[ $cache != *no-store* ]]; then
  printf '  FAIL  %-50s Cache-Control is %q, expected no-store\n' /api/games "$cache"; failures=$((failures + 1))
elif [[ ${cf^^} == HIT || ${cf^^} == STALE || ${cf^^} == UPDATING || ${cf^^} == REVALIDATED ]]; then
  printf '  FAIL  %-50s served from the Cloudflare cache (cf-cache-status %s)\n' /api/games "$cf"
  failures=$((failures + 1))
else
  printf '  ok    %-50s 200, Cache-Control %s%s\n' /api/games "$cache" "${cf:+, cf-cache-status $cf}"
fi

if ((failures)); then
  echo "$failures check(s) failed."; exit 1
fi
echo 'All checks passed.'
