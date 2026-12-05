#!/usr/bin/env bash
# Dumps the website's PostgreSQL database, checksums the dump and prunes old dumps
# (docs/release-runbook.md, Backups). Run it from anywhere; it uses this checkout's Compose files.
#
#   bash scripts/backup-prod-db.sh --prod                  # production: both Compose files
#   bash scripts/backup-prod-db.sh --prod --verify         # also restore it in isolation and compare
#   bash scripts/backup-prod-db.sh --local --dir /tmp/x    # the local stack (pwDEV), for testing
#
# Options:
#   --prod | --local   which Compose files to use (one is required; production never by default)
#   --dir DIR          where dumps go (default: ~/website-backups); created with mode 700
#   --keep-days N      delete this script's own dumps older than N days (default 14; 0 keeps all)
#   --verify           restore the new dump into a throwaway postgres:15-alpine container with no
#                      network and tmpfs storage, then compare table fingerprints with the live
#                      database (scripts/db-fingerprints.sql; page_views is compared up to the
#                      dump's newest row). Other tables written since the dump also differ: run it
#                      while Memorycard is stopped when an exact comparison is needed.
#
# Nightly (cron, as the user that runs Docker; output goes to a private log):
#   15 4 * * * cd /home/<user>/app && bash scripts/backup-prod-db.sh --prod >> ~/website-backups/backup.log 2>&1
#
# The database name, user and password are read inside the postgres container from its own
# environment, so no secret is read, printed or passed on a command line here. Dumps contain
# visitor IPs and Memorycard's Discord IDs: they are private (files 600, directory 700), never
# copied into the repository, and retention (--keep-days) is what bounds how long erased player
# data survives in backups. Only files named pw-<database>-<UTC time>.dump[.unverified][.sha256]
# in DIR are ever deleted, the 3 newest good dumps never, and a failed run deletes nothing.
set -euo pipefail
umask 077

usage() {
  echo 'Usage: bash scripts/backup-prod-db.sh (--prod | --local) [--dir DIR] [--keep-days N] [--verify]' >&2
  exit 2
}

target='' dir="$HOME/website-backups" keep_days=14 verify=false
while [[ $# -gt 0 ]]; do
  case $1 in
    --prod) target=prod ;;
    --local) target=local ;;
    --dir) [[ $# -ge 2 ]] || usage; dir=$2; shift ;;
    --keep-days) [[ $# -ge 2 && $2 =~ ^[0-9]+$ ]] || usage; keep_days=$2; shift ;;
    --verify) verify=true ;;
    *) usage ;;
  esac
  shift
done
[[ -n $target ]] || usage

cd "$(dirname "$0")/.."
repo=$PWD
if [[ $target == prod ]]; then
  compose=(docker compose -f docker-compose.yml -f docker-compose.prod.yml)
else
  compose=(docker compose)
fi
log() { printf '%s %s\n' "$(date -u +%FT%TZ)" "$*"; }

mkdir -p "$dir"
chmod 700 "$dir"
exec 9> "$dir/.backup.lock"
if ! flock -n 9; then
  log 'another backup is running; nothing done'
  exit 1
fi

container=$("${compose[@]}" ps -q postgres)
[[ -n $container ]] || { log 'the postgres service is not running'; exit 1; }
in_db() {  # in_db COMMAND...: run inside the postgres container with its own credentials.
  "${compose[@]}" exec -T postgres sh -c 'export PGPASSWORD="$POSTGRES_PASSWORD"; exec "$@" -U "$POSTGRES_USER" -d "$POSTGRES_DB"' sh "$@"
}
database=$("${compose[@]}" exec -T postgres sh -c 'printf %s "$POSTGRES_DB"')
[[ $database =~ ^[A-Za-z0-9_]+$ ]] || { log 'unexpected database name'; exit 1; }

stamp=$(date -u +%Y%m%dT%H%M%SZ)
dump="$dir/pw-$database-$stamp.dump"
# A new dump only takes a good dump's name once pg_dump succeeded and the archive reads back
# completely; a failed run never deletes, replaces or prunes anything, so the last good backup
# stays. A dump that fails --verify is renamed *.dump.unverified (kept for inspection, never
# counted as good, pruned by age like the rest).
log "dumping $database to $dump"
if ! in_db pg_dump -Fc > "$dump.partial"; then
  rm -f "$dump.partial"
  log 'pg_dump FAILED; nothing changed, earlier backups kept'
  exit 1
fi
if ! "${compose[@]}" exec -T postgres pg_restore --list < "$dump.partial" > /dev/null 2>&1; then
  rm -f "$dump.partial"
  log 'the new dump is not a complete archive (pg_restore --list failed); nothing changed, earlier backups kept'
  exit 1
fi
mv "$dump.partial" "$dump"
(cd "$dir" && sha256sum "$(basename "$dump")" > "$(basename "$dump").sha256")
log "dump $(stat -c %s "$dump") bytes, sha256 $(cut -c1-16 "$dump.sha256")..."

unverified() {  # unverified REASON: demote the new dump; the earlier good ones are untouched.
  mv "$dump" "$dump.unverified"
  mv "$dump.sha256" "$dump.unverified.sha256"
  log "$1; the new dump is kept as $(basename "$dump").unverified, earlier backups kept, nothing pruned"
  exit 1
}

if $verify; then
  (cd "$dir" && sha256sum --quiet -c "$(basename "$dump").sha256") || unverified 'checksum mismatch'
  scratch="pw-backup-verify-$$"
  cleanup() { docker rm -f "$scratch" >/dev/null 2>&1 || true; }
  trap cleanup EXIT
  # No network, tmpfs storage, throwaway credentials: nothing persists and nothing can connect.
  docker run -d --name "$scratch" --network none --tmpfs /var/lib/postgresql/data \
    -e POSTGRES_USER=verify -e POSTGRES_PASSWORD=verify -e POSTGRES_DB=verify \
    postgres:15-alpine >/dev/null
  # Over TCP: the image's initialisation server listens on the socket only, so this waits for
  # the real server. Loopback exists even without a network.
  ready=false
  for _ in $(seq 90); do
    if docker exec "$scratch" pg_isready -h 127.0.0.1 -U verify -d verify -q 2>/dev/null; then
      ready=true; break
    fi
    sleep 1
  done
  $ready || unverified 'the verification database did not start'
  log 'restoring into an isolated container'
  if ! docker exec -i "$scratch" pg_restore -U verify -d verify --no-owner --no-privileges \
      --exit-on-error --single-transaction < "$dump"; then
    unverified 'restore FAILED: the dump is not usable'
  fi
  restored=$(docker exec -i "$scratch" psql -U verify -d verify -X -At -v ON_ERROR_STOP=1 \
    < "$repo/scripts/db-fingerprints.sql")
  bound=$(sed -n 's/^page_views (id <= \([0-9]*\)).*/\1/p' <<< "$restored")
  live=$("${compose[@]}" exec -T postgres sh -c \
    'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -X -At -v ON_ERROR_STOP=1 -v page_views_max='"${bound:-0}" \
    < "$repo/scripts/db-fingerprints.sql")
  echo "Restored fingerprints (table|rows|hash):"
  sed 's/^/  /' <<< "$restored"
  if [[ $restored == "$live" ]]; then
    log 'verified: the restored copy matches the live database'
  else
    log 'verify: the restored copy differs from the live database in these tables:'
    diff <(echo "$restored") <(echo "$live") | sed -n 's/^> /  live now: /p'
    unverified 'the fingerprints differ (if nothing wrote to those tables since the dump, the backup is NOT good)'
  fi
fi

# Pruning runs only after a good backup. It deletes this script's own files older than
# --keep-days, but never the 3 newest good dumps, whatever their age (a stopped clock, or a
# long run of failures followed by one success, cannot leave fewer than 3).
if ((keep_days > 0)); then
  mapfile -t good < <(find "$dir" -maxdepth 1 -type f -regextype posix-extended \
    -regex '.*/pw-[A-Za-z0-9_]+-[0-9]{8}T[0-9]{6}Z\.dump' -printf '%f\n' | sort -r)
  for name in "${good[@]:3}"; do
    if [[ -n $(find "$dir/$name" -mmin +$((keep_days * 1440))) ]]; then
      rm -f -- "$dir/$name" "$dir/$name.sha256"
      log "pruned $name"
    fi
  done
  while IFS= read -r -d '' old; do
    rm -f -- "$old"
    log "pruned $(basename "$old")"
  done < <(find "$dir" -maxdepth 1 -type f -regextype posix-extended \
             -regex '.*/pw-[A-Za-z0-9_]+-[0-9]{8}T[0-9]{6}Z\.dump\.unverified(\.sha256)?' \
             -mmin +$((keep_days * 1440)) -print0)
fi
log 'done'
