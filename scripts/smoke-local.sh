#!/usr/bin/env bash
# Read-only smoke test for the running site (default: the local stack via Caddy).
# Checks every existing public API endpoint and the SPA routes, and asserts that
# analytics/stats responses never contain visitor IPs, that Memorycard (/api/games) responses
# never contain Discord IDs, that metrics timestamps are UTC
# instants, and that invalid input is rejected with 400 rather than a 500.
#
#   bash scripts/smoke-local.sh                    # test http://localhost:8088
#   bash scripts/smoke-local.sh --track            # also POST one /api/track row (localhost only)
#   SMOKE_BASE_URL=http://localhost:9000 bash scripts/smoke-local.sh
#
# Requires curl and python3. Exit status is non-zero if any check fails.
set -uo pipefail

base=${SMOKE_BASE_URL:-http://localhost:8088}
base=${base%/}
track=false
for arg in "$@"; do
  case "$arg" in
    --track) track=true ;;
    *) echo 'Usage: bash scripts/smoke-local.sh [--track]' >&2; exit 2 ;;
  esac
done

failures=0
pass() { printf '  ok    %s\n' "$1"; }
fail() { printf '  FAIL  %s: %s\n' "$1" "$2"; failures=$((failures + 1)); }

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# check_json PATH KIND [REQUIRED_KEYS...]
# KIND: object | array | object-or-empty (an empty body is allowed, e.g. before the first metrics sample)
check_json() {
  local path=$1 kind=$2; shift 2
  local code
  code=$(curl -sS -o "$tmp/body" -w '%{http_code}' "$base$path") || { fail "$path" 'request failed'; return; }
  [[ $code == 200 ]] || { fail "$path" "HTTP $code"; return; }
  local msg
  if msg=$(python3 -I - "$tmp/body" "$kind" "$path" "$@" <<'PY'
import ipaddress, json, sys
body_file, kind, path, *required = sys.argv[1:]
raw = open(body_file, encoding="utf-8").read()
if not raw.strip():
    if kind == "object-or-empty":
        print("empty body (allowed)"); sys.exit(0)
    print("empty body"); sys.exit(1)
try:
    data = json.loads(raw)
except ValueError as e:
    print(f"invalid JSON: {e}"); sys.exit(1)
want = list if kind == "array" else dict
if not isinstance(data, want):
    print(f"expected {want.__name__}, got {type(data).__name__}"); sys.exit(1)
rows = data if isinstance(data, list) else [data]
for key in required:
    if rows and any(key not in r for r in rows if isinstance(r, dict)):
        print(f"missing key {key!r}"); sys.exit(1)
# Privacy: stats/analytics responses must never expose visitor IPs.
if path.startswith("/api/stats/"):
    def walk(v, k=None):
        if isinstance(v, dict):
            for kk, vv in v.items():
                if kk.lower() in {"ip", "ipaddress", "ip_address", "iphash", "ip_hash", "connectingip"}:
                    raise ValueError(f"IP-like key {kk!r}")
                walk(vv, kk)
        elif isinstance(v, list):
            for vv in v:
                walk(vv, k)
        elif isinstance(v, str):
            try:
                ipaddress.ip_address(v.strip())
            except ValueError:
                return
            raise ValueError(f"IP address value in {k!r}")
    try:
        walk(data)
    except ValueError as e:
        print(str(e)); sys.exit(1)
    # Referrers are origins only and paths carry no query or fragment (VisitUrls). A referrer
    # domain is a bare host or one of the two labels; IP-address hosts are withheld (D70).
    import re
    for r in rows:
        if not isinstance(r, dict):
            continue
        ref = r.get("referrer")
        if ref is not None and not re.fullmatch(r"https?://(\[[^\]/?#]*\]|[^/?#@:\[\]]+)", ref):
            print("referrer is not a bare origin"); sys.exit(1)
        p = r.get("path")
        if isinstance(p, str) and ("?" in p or "#" in p):
            print("path carries a query or fragment"); sys.exit(1)
        d = r.get("domain")
        if isinstance(d, str) and d not in ("(direct / none)", "(ip address)") and re.search(r"[/?#@:]", d):
            print("referrer domain is not a bare host"); sys.exit(1)
# Privacy: Memorycard responses identify players by slug and name only, never by Discord ID.
if path.startswith("/api/games"):
    def ids(v, k=None):
        if isinstance(v, dict):
            for kk, vv in v.items():
                if "discord" in kk.lower() or kk.lower() in {"id", "userid", "user_id", "playerid", "player_id"}:
                    raise ValueError(f"ID-like key {kk!r}")
                ids(vv, kk)
        elif isinstance(v, list):
            for vv in v:
                ids(vv, k)
        elif isinstance(v, bool):
            return
        elif isinstance(v, int) and abs(v) >= 10**15:
            raise ValueError(f"snowflake-sized number in {k!r}")
        elif isinstance(v, str) and v.isdigit() and 15 <= len(v) <= 20:
            raise ValueError(f"snowflake-like string in {k!r}")
    try:
        ids(data)
    except ValueError as e:
        print(str(e)); sys.exit(1)
print(f"{len(rows)} row(s)" if isinstance(data, list) else "object")
PY
  ); then
    pass "$path ($msg)"
  else
    fail "$path" "$msg"
  fi
}

check_spa() {
  local path=$1 code
  code=$(curl -sS -o "$tmp/page" -w '%{http_code}' "$base$path") || { fail "SPA $path" 'request failed'; return; }
  if [[ $code == 200 ]] && grep -q 'id="root"' "$tmp/page"; then
    pass "SPA $path"
  else
    fail "SPA $path" "HTTP $code or index.html not served"
  fi
}

echo "Smoke test against $base"

echo 'API:'
check_json /api/ping object pong
check_json /api/actuator/health object status
if [[ $(cat "$tmp/body" 2>/dev/null) != *'"UP"'* ]]; then fail /api/actuator/health 'status is not UP'; fi
check_json /api/uptime object uptimeDays uptimeHours uptimeMinutes
check_json /api/randomSong object id title artist
check_json /api/randomMovie object id title
check_json '/api/stats/summary' object totalVisits uniqueVisitors countries sinceDays
check_json '/api/stats/traffic-by-day?days=14' array date visits
check_json '/api/stats/top-pages?limit=10' array path hits
check_json '/api/stats/top-referrers?limit=10' array domain hits
check_json '/api/stats/top-countries?limit=10' array country hits
check_json '/api/stats/recent?limit=20' array ts path
check_json /api/system/current object-or-empty
check_json /api/system/history array

if [[ -s $tmp/body ]] && ! python3 -I -c '
import json, re, sys
rows = json.load(open(sys.argv[1]))
bad = [r.get("timestamp") for r in rows if not re.search(r"(Z|[+-]\d{2}:?\d{2})$", str(r.get("timestamp", "")))]
sys.exit(1 if bad else 0)' "$tmp/body"; then
  fail /api/system/history 'timestamps lack a UTC offset (expected ISO instants such as ...Z)'
fi

# check_status METHOD PATH EXPECTED_CODE: invalid input must be rejected cleanly, never with a 500.
check_status() {
  local method=$1 path=$2 want=$3 code
  code=$(curl -sS -o /dev/null -w '%{http_code}' -X "$method" "$base$path") || { fail "$method $path" 'request failed'; return; }
  if [[ $code == "$want" ]]; then pass "$method $path -> $code"; else fail "$method $path" "HTTP $code, expected $want"; fi
}

echo 'Input validation (no 500s):'
check_status GET '/api/stats/top-pages?limit=-1' 400
check_status GET '/api/stats/recent?limit=0' 400
check_status GET '/api/stats/summary?days=-5' 400
check_status GET '/api/stats/traffic-by-day?days=100000' 400
check_status GET '/api/stats/top-pages?limit=abc' 400
check_status POST '/api/track' 400   # no path and no referer; writes nothing

echo 'Memorycard public API (read-only; empty until results are imported):'
check_json /api/games object games
check_json /api/games/players object players
check_json /api/games/medals object medals players
check_json "/api/games/daily?date=$(TZ=America/New_York date +%F)" object date boards
for game in maptap geohistory tradle; do
  check_json "/api/games/$game/leaderboard" object game available minPlayed rule players
  check_json "/api/games/$game/leaderboard?from=2026-01-01&to=2026-01-31" object game players
  check_json "/api/games/$game/rounds" object game results
  check_json "/api/games/$game/puzzles" object game puzzles hardest easiest
  check_json "/api/games/$game/records" object game topResults biggestMargins
done
check_status GET '/api/games/daily' 400
check_status GET '/api/games/nope/leaderboard' 404
check_status GET '/api/games/maptap/records?player=' 400
check_status GET '/api/games/maptap/rounds?player=nobody-here' 404
check_status GET '/api/games/maptap/players/nobody-here/history' 404
check_status GET '/api/games/maptap/leaderboard?from=2026-01-01&to=2027-06-01' 400

echo 'Frontend routes (served by Caddy as index.html):'
for route in / /stats /status /projects /memorycard /memorycard/leaderboards /memorycard/players \
  /memorycard/players/someone /memorycard/analysis '/memorycard?date=2026-11-20'; do check_spa "$route"; done

if $track; then
  echo 'Tracking:'
  case "$base" in
    http://localhost:*|http://127.0.0.1:*)
      code=$(curl -sS -o /dev/null -w '%{http_code}' -X POST "$base/api/track?path=%2F__smoke-test")
      if [[ $code == 202 ]]; then pass 'POST /api/track (wrote one local row, path=/__smoke-test)'; else fail 'POST /api/track' "HTTP $code"; fi
      code=$(curl -sS -o /dev/null -w '%{http_code}' -X POST -H 'CF-IPCountry: XYZ' "$base/api/track?path=%2F__smoke-test-country")
      if [[ $code == 202 ]]; then pass 'POST /api/track with invalid CF-IPCountry (stored as unknown)'; else fail 'POST /api/track invalid country' "HTTP $code"; fi
      ;;
    *) fail 'POST /api/track' 'refused: --track only runs against localhost, never production analytics' ;;
  esac
fi

if ((failures)); then
  echo "$failures check(s) failed."; exit 1
fi
echo 'All checks passed.'
