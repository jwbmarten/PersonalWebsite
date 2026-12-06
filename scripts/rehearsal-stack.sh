#!/usr/bin/env bash
# Disposable stack for the real-data dress rehearsal (Checkpoint B; docs/integration-plan.md).
#
#   bash scripts/rehearsal-stack.sh up       # build the release candidate and start the stack
#   bash scripts/rehearsal-stack.sh refresh  # rebuild the API and frontend at HEAD; keep the database
#   bash scripts/rehearsal-stack.sh status
#   bash scripts/rehearsal-stack.sh psql "<sql>"
#   bash scripts/rehearsal-stack.sh down     # remove containers, network, state and the env file
#
# Never pwDEV, the running local stack or the Raspberry Pi. On a private Docker network:
#   - PostgreSQL 15 with its data on tmpfs (real data never reaches the disk; gone on `down`
#     or a restart), no published port;
#   - the API image built from this commit (SPRING_PROFILES_ACTIVE=prod, as in production; a
#     random ingestion token), published on 127.0.0.1:${REHEARSAL_API_PORT:-18180} for
#     Memorycard's owner commands only;
#   - Caddy with the repository's Caddyfile (unchanged; the API container has the alias site_api)
#     serving a snapshot of this commit's production build, on 127.0.0.1:${REHEARSAL_WEB_PORT:-18188}.
# Writes the Memorycard env file ../discord-memorycard/.env.rehearsal (mode 600, gitignored):
# live mode, the API URL and the token, to be layered over .env.prod.
set -euo pipefail
umask 077

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
MEMORYCARD=$(cd "${MEMORYCARD_REPO:-$ROOT/../discord-memorycard}" && pwd)
API_PORT=${REHEARSAL_API_PORT:-18180}
WEB_PORT=${REHEARSAL_WEB_PORT:-18188}
NET=mc-rehearsal DB=mc-rehearsal-db API=mc-rehearsal-api WEB=mc-rehearsal-caddy
STATE=${XDG_STATE_HOME:-$HOME/.local/state}/memorycard-rehearsal
ENV_FILE="$MEMORYCARD/.env.rehearsal"
LOG_OPTS=(--log-driver json-file --log-opt max-size=10m --log-opt max-file=3)

fail() { printf 'rehearsal: %s\n' "$*" >&2; exit 1; }
in_use() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }
healthy() { curl -fsS "http://127.0.0.1:$API_PORT/actuator/health" 2>/dev/null | grep -q '"UP"'; }

up() {
  [[ ! -e "$STATE" ]] || fail "already up (or not cleaned): run 'down' first"
  for c in $DB $API $WEB; do docker inspect "$c" >/dev/null 2>&1 && fail "container $c exists: run 'down' first"; done
  in_use "$API_PORT" && fail "127.0.0.1:$API_PORT is in use: set REHEARSAL_API_PORT"
  in_use "$WEB_PORT" && fail "127.0.0.1:$WEB_PORT is in use: set REHEARSAL_WEB_PORT"
  [[ -z $(git -C "$ROOT" status --porcelain) ]] || fail "the website tree has changes: the rehearsal runs a committed revision"
  local rev; rev=$(git -C "$ROOT" rev-parse --short=12 HEAD)
  local image="site-api:rehearsal-$rev"
  mkdir -p "$STATE"

  echo "Building the release candidate at $rev"
  docker build -q -t "$image" "$ROOT/services/api" >/dev/null
  (cd "$ROOT/client" && npm run build >/dev/null)
  node "$ROOT/scripts/check-memorycard-build.mjs"
  cp -r "$ROOT/client/dist" "$STATE/dist"
  chmod -R a+rX "$STATE/dist" && chmod 755 "$STATE"   # readable by Caddy's user in its container

  local token password
  token=$(openssl rand -hex 32)
  password=$(openssl rand -hex 16)
  docker network create "$NET" >/dev/null
  docker run -d --name "$DB" --network "$NET" --tmpfs /var/lib/postgresql/data "${LOG_OPTS[@]}" \
    -e POSTGRES_DB=rehearsal -e POSTGRES_USER=rehearsal -e POSTGRES_PASSWORD="$password" \
    postgres:15-alpine >/dev/null
  for _ in $(seq 60); do docker exec "$DB" pg_isready -h 127.0.0.1 -U rehearsal -d rehearsal -q 2>/dev/null && break; sleep 1; done
  docker run -d --name "$API" --network "$NET" --network-alias site_api --memory 768m "${LOG_OPTS[@]}" \
    -p "127.0.0.1:$API_PORT:8080" \
    -e SPRING_PROFILES_ACTIVE=prod \
    -e SPRING_DATASOURCE_URL=jdbc:postgresql://$DB:5432/rehearsal \
    -e SPRING_DATASOURCE_USERNAME=rehearsal -e SPRING_DATASOURCE_PASSWORD="$password" \
    -e MEMORYCARD_INGEST_TOKEN="$token" \
    "$image" >/dev/null
  docker run -d --name "$WEB" --network "$NET" "${LOG_OPTS[@]}" -p "127.0.0.1:$WEB_PORT:80" \
    -v "$ROOT/caddy/Caddyfile:/etc/caddy/Caddyfile:ro" -v "$STATE/dist:/srv:ro" caddy:2-alpine >/dev/null
  for _ in $(seq 120); do healthy && break; sleep 1; done
  healthy || { docker logs --tail 20 "$API"; fail "the API is not healthy"; }

  printf '%s\n' "# Written by PersonalWebsite/scripts/rehearsal-stack.sh; removed by 'down'." \
    "MEMORYCARD_MODE=live" "API_BASE_URL=http://127.0.0.1:$API_PORT" \
    "MEMORYCARD_INGEST_TOKEN=$token" > "$ENV_FILE"
  printf '%s\n' "$rev" > "$STATE/revision"
  echo "Rehearsal stack up at $rev:"
  echo "  dashboard  http://127.0.0.1:$WEB_PORT/memorycard   (production build through Caddy)"
  echo "  API        http://127.0.0.1:$API_PORT              (owner commands; loopback only)"
  echo "  Memorycard uv run --env-file .env.prod --env-file .env.rehearsal memorycard ..."
}

# Replaces the API and Caddy with this commit's build and keeps the database container, so data
# already imported survives. The token and database password are read from the old API container
# into variables, never displayed; .env.rehearsal stays valid.
refresh() {
  [[ -e "$STATE/revision" ]] || fail "not up: run 'up' first"
  docker inspect "$DB" >/dev/null 2>&1 || fail "the database container is gone: run 'down', then 'up'"
  docker inspect "$API" >/dev/null 2>&1 || fail "the API container is gone: its settings cannot be reused"
  [[ -z $(git -C "$ROOT" status --porcelain) ]] || fail "the website tree has changes: the rehearsal runs a committed revision"
  local rev; rev=$(git -C "$ROOT" rev-parse --short=12 HEAD)
  local image="site-api:rehearsal-$rev"
  local settings token password
  settings=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$API")
  token=$(sed -n 's/^MEMORYCARD_INGEST_TOKEN=//p' <<<"$settings")
  password=$(sed -n 's/^SPRING_DATASOURCE_PASSWORD=//p' <<<"$settings")
  unset settings
  [[ -n "$token" && -n "$password" ]] || fail "could not read the API container's settings"

  echo "Building the release candidate at $rev"
  docker build -q -t "$image" "$ROOT/services/api" >/dev/null
  (cd "$ROOT/client" && npm run build >/dev/null)
  node "$ROOT/scripts/check-memorycard-build.mjs"
  docker rm -f "$WEB" "$API" >/dev/null
  rm -rf "$STATE/dist" && cp -r "$ROOT/client/dist" "$STATE/dist" && chmod -R a+rX "$STATE/dist"
  docker run -d --name "$API" --network "$NET" --network-alias site_api --memory 768m "${LOG_OPTS[@]}" \
    -p "127.0.0.1:$API_PORT:8080" \
    -e SPRING_PROFILES_ACTIVE=prod \
    -e SPRING_DATASOURCE_URL=jdbc:postgresql://$DB:5432/rehearsal \
    -e SPRING_DATASOURCE_USERNAME=rehearsal -e SPRING_DATASOURCE_PASSWORD="$password" \
    -e MEMORYCARD_INGEST_TOKEN="$token" \
    "$image" >/dev/null
  unset token password
  docker run -d --name "$WEB" --network "$NET" "${LOG_OPTS[@]}" -p "127.0.0.1:$WEB_PORT:80" \
    -v "$ROOT/caddy/Caddyfile:/etc/caddy/Caddyfile:ro" -v "$STATE/dist:/srv:ro" caddy:2-alpine >/dev/null
  for _ in $(seq 120); do healthy && break; sleep 1; done
  healthy || { docker logs --tail 20 "$API"; fail "the API is not healthy"; }
  printf '%s\n' "$rev" > "$STATE/revision"
  echo "Rehearsal stack refreshed at $rev (database kept)"
}

status() {
  [[ -e "$STATE/revision" ]] && echo "revision $(cat "$STATE/revision")"
  docker ps -a --filter "name=^mc-rehearsal" --format '{{.Names}}\t{{.Image}}\t{{.Status}}\t{{.Ports}}'
  healthy && echo "API healthy" || echo "API not healthy"
}

down() {
  docker rm -f $WEB $API $DB >/dev/null 2>&1 || true
  docker network rm $NET >/dev/null 2>&1 || true
  rm -rf "$STATE" "$ENV_FILE"
  echo "rehearsal stack down: containers, network, tmpfs database, frontend snapshot and .env.rehearsal removed"
}

case "${1:-}" in
  up) up ;;
  refresh) refresh ;;
  status) status ;;
  psql) shift; docker exec "$DB" psql -U rehearsal -d rehearsal -X -At -v ON_ERROR_STOP=1 -c "$1" ;;
  down) down ;;
  *) echo "usage: bash scripts/rehearsal-stack.sh up|refresh|status|psql \"<sql>\"|down" >&2; exit 2 ;;
esac
