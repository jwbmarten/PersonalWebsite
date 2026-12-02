#!/usr/bin/env bash
# Build client/dist locally and copy it into the production Caddy web root on the Pi.
# Uploads hashed assets first and index.html last, never deletes remote files, and
# never touches .env, Compose, containers, or the database. Caddy bind-mounts the
# directory, so files go live as soon as they are written; no restart is needed.
#
#   bash scripts/deploy-frontend.sh [--dry-run]  # default: build locally, then `rsync -n` (SSHes to the Pi, read-only)
#   bash scripts/deploy-frontend.sh --apply      # build locally and transfer (needs approval)
#
# Each file is written atomically by rsync (temp file + rename), but the release
# as a whole is not atomic.
set -euo pipefail

readonly PI_HOST=mypi
readonly REMOTE_APP=/home/jwb/app
readonly REMOTE_DIST=$REMOTE_APP/client/dist
readonly SSH_CMD=(ssh -o StrictHostKeyChecking=yes)

usage() { echo 'Usage: bash scripts/deploy-frontend.sh [--dry-run|--apply]' >&2; exit 2; }
[[ $# -le 1 ]] || usage
case "${1:---dry-run}" in
  --dry-run) flags=(-avhn); apply=false ;;
  --apply)   flags=(-avh);  apply=true ;;
  *) usage ;;
esac

cd "$(git -C "$(dirname "${BASH_SOURCE[0]}")" rev-parse --show-toplevel)"

# Source checks: --apply requires a clean tree and a commit that exists on GitHub.
problems=()
[[ -z $(git status --porcelain) ]] || problems+=('working tree has uncommitted or untracked changes')
[[ -n $(git branch -r --contains HEAD) ]] || problems+=('HEAD is not on any remote-tracking branch (push it, then fetch)')
if ((${#problems[@]})); then
  for p in "${problems[@]}"; do echo "Source check: $p" >&2; done
  if $apply; then echo 'Refusing to deploy.' >&2; exit 1; fi
  echo 'Continuing: warnings only for --dry-run.' >&2
fi

# Dependencies are not reinstalled here; warn if the lockfile changed since the last install.
# All frontend dependencies (including Recharts) live in client/.
if [[ ! -e client/node_modules/.package-lock.json || client/package-lock.json -nt client/node_modules/.package-lock.json ]]; then
  echo "Warning: client/node_modules may be stale; run 'npm ci' in client before deploying." >&2
fi

echo "Source commit: $(git rev-parse HEAD)"

# Confirm the destination is the existing production app and web root; never create them.
"${SSH_CMD[@]}" "$PI_HOST" "test -f '$REMOTE_APP/docker-compose.prod.yml' && test -d '$REMOTE_DIST'" \
  || { echo "Remote check failed: $PI_HOST:$REMOTE_DIST missing, or SSH/host key not set up." >&2; exit 1; }

(cd client && npm run build)
test -s client/dist/index.html || { echo 'Build produced no client/dist/index.html.' >&2; exit 1; }

# Assets first, index.html last; keep old hashed assets for cached pages and rollback.
# Safeguard: never upload Windows *:Zone.Identifier sidecars. They are no longer tracked and are
# gitignored, but a stray local copy in client/public would otherwise be copied into dist by Vite.
common=("${flags[@]}" -e "${SSH_CMD[*]}" --exclude='*:Zone.Identifier')
rsync "${common[@]}" --exclude='/index.html' client/dist/ "$PI_HOST:$REMOTE_DIST/"
rsync "${common[@]}" client/dist/index.html "$PI_HOST:$REMOTE_DIST/index.html"

if $apply; then
  echo 'Frontend transferred. Verify the public site and API manually.'
else
  echo 'Dry run only: no remote files changed. Review output before using --apply.'
fi
