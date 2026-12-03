#!/usr/bin/env bash
# Verifies that the repository's Caddyfile never proxies /api/internal* (memorycard-design.md §8).
#
# Runs entirely in throwaway containers on a private Docker network: a stub upstream named
# site_api (it echoes the path it received) and caddy:2-alpine with ./caddy/Caddyfile. It never
# touches the running stack, the database or the network outside this machine.
#
#   bash scripts/check-caddy-internal-block.sh
#   CADDYFILE=/path/to/Caddyfile bash scripts/check-caddy-internal-block.sh   # check another file
#
# Exit status is non-zero if any internal path variant reaches the upstream, or if an ordinary
# /api path is no longer proxied.
set -uo pipefail

cd "$(dirname "$0")/.."
suffix="caddycheck-$$"
network="$suffix-net"
stub="$suffix-stub"
proxy="$suffix-proxy"
tmp=$(mktemp -d)

cleanup() {
  docker rm -f "$proxy" "$stub" >/dev/null 2>&1
  docker network rm "$network" >/dev/null 2>&1
  rm -rf "$tmp"
}
trap cleanup EXIT

# The stub answers every request with the path it saw, so a leak is unmistakable, and logs every
# request it receives, so the script can also prove that blocked requests never arrived.
cat > "$tmp/Stubfile" <<'EOF'
:8080 {
  log {
    output stdout
    format json
  }
  respond "UPSTREAM {uri}" 200
}
EOF
mkdir "$tmp/srv"
echo '<!doctype html><title>spa</title>' > "$tmp/srv/index.html"

docker network create "$network" >/dev/null
docker run -d --name "$stub" --network "$network" --network-alias site_api \
  -v "$tmp/Stubfile:/etc/caddy/Caddyfile:ro" caddy:2-alpine >/dev/null
docker run -d --name "$proxy" --network "$network" -p 127.0.0.1::80 \
  -v "$(realpath "${CADDYFILE:-caddy/Caddyfile}"):/etc/caddy/Caddyfile:ro" -v "$tmp/srv:/srv:ro" caddy:2-alpine >/dev/null

port=$(docker port "$proxy" 80/tcp | head -n1 | sed 's/.*://')
base="http://127.0.0.1:$port"
for _ in $(seq 50); do
  curl -s -o /dev/null "$base/api/ping" && break
  sleep 0.2
done

failures=0
check() {  # check PATH EXPECTED_STATUS MUST_REACH_UPSTREAM(yes|no)
  local path=$1 want=$2 reach=$3 code body
  body=$(curl -s --path-as-is -o - -w '\n%{http_code}' "$base$path")
  code=${body##*$'\n'}
  body=${body%$'\n'*}
  if [[ $reach == no && $body == UPSTREAM* ]]; then
    printf '  FAIL  %-45s reached the upstream (%s)\n' "$path" "$code"; failures=$((failures + 1))
  elif [[ $code != "$want" ]]; then
    printf '  FAIL  %-45s HTTP %s, expected %s\n' "$path" "$code" "$want"; failures=$((failures + 1))
  elif [[ $reach == yes && $body != UPSTREAM* ]]; then
    printf '  FAIL  %-45s was not proxied\n' "$path"; failures=$((failures + 1))
  else
    printf '  ok    %-45s HTTP %s\n' "$path" "$code"
  fi
}

echo "Caddy internal-path block ($base):"
for path in /api/internal /api/internal/ /api/internal/memorycard/messages /api/internal/memorycard/status \
            /api//internal/memorycard/messages /api/./internal/memorycard/messages \
            /api/x/../internal/memorycard/messages /api/%69nternal/memorycard/messages \
            /api/INTERNAL/memorycard/messages /api/Internal/memorycard/messages \
            /api/internal%2Fmemorycard%2Fmessages "/api/internal;x/memorycard/messages" \
            "/api/internal/memorycard/messages?x=1" /api/internal/memorycard/recaps/2026-11-28/claim \
            /api/internal/memorycard/stats/maptap/leaderboard; do
  check "$path" 404 no
done
check /api/ping 200 yes
check /api/stats/summary 200 yes
check /api/games/maptap/leaderboard 200 yes

# Every request the upstream ever received must be one of the ordinary, proxied paths (Caddy
# strips /api). Anything else, including the readiness pings, would show up here.
sleep 0.5  # let the stub flush its access log
received=$(docker logs "$stub" 2>/dev/null | grep -o '"uri":"[^"]*"' | sed 's/"uri":"//; s/"$//' | sort | uniq -c)
echo "Requests received by the upstream:"
echo "$received" | sed 's/^/  /'
unexpected=$(echo "$received" | awk '{print $2}' | grep -v -x -e '/ping' -e '/stats/summary' -e '/games/maptap/leaderboard' || true)
if [[ -z "$received" ]]; then
  echo "  FAIL  the upstream logged no requests at all: cannot prove the block"; failures=$((failures + 1))
elif [[ -n "$unexpected" ]]; then
  echo "  FAIL  the upstream received: $unexpected"; failures=$((failures + 1))
else
  echo "  ok    no blocked request reached the upstream"
fi

if (( failures )); then
  echo "$failures check(s) failed"
  exit 1
fi
echo "All checks passed."
