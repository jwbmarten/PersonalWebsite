#!/usr/bin/env bash
# Build the Spring Boot API as a linux/arm64 image for the Raspberry Pi and,
# only with --publish, push it to GHCR under a new, unique tag.
# This script never contacts the Pi and never changes production.
#
#   bash scripts/deploy-backend.sh [--dry-run]  # default: local checks, print the build command
#   bash scripts/deploy-backend.sh --build      # build the arm64 image locally; no push
#   bash scripts/deploy-backend.sh --publish    # build and push to GHCR (needs approval)
#
# The build context is `git archive HEAD:services/api`, so the image contains
# exactly the committed source: no ignored files (target/, IDE files) and no
# uncommitted edits.
set -euo pipefail

readonly IMAGE_REPO=ghcr.io/jwbmarten/site-api
readonly BUILDER=default
readonly PLATFORM=linux/arm64
readonly CONTEXT_DIR=services/api

usage() { echo 'Usage: bash scripts/deploy-backend.sh [--dry-run|--build|--publish]' >&2; exit 2; }
[[ $# -le 1 ]] || usage
mode=${1:---dry-run}
case "$mode" in --dry-run|--build|--publish) ;; *) usage ;; esac

cd "$(git -C "$(dirname "${BASH_SOURCE[0]}")" rev-parse --show-toplevel)"

# Source checks: --publish requires a clean tree and a commit that exists on GitHub,
# so every published tag can be traced to pushed source. Other modes only warn
# (the build context is HEAD either way, so uncommitted edits are never included).
problems=()
[[ -z $(git status --porcelain) ]] || problems+=('working tree has uncommitted or untracked changes (they are NOT included in the image)')
[[ -n $(git branch -r --contains HEAD) ]] || problems+=('HEAD is not on any remote-tracking branch (push it, then fetch)')
if ((${#problems[@]})); then
  for p in "${problems[@]}"; do echo "Source check: $p" >&2; done
  [[ $mode != --publish ]] || { echo 'Refusing to publish.' >&2; exit 1; }
  echo "Continuing: warnings only for $mode." >&2
fi

# Local prerequisites (no network access needed).
docker info >/dev/null 2>&1 || { echo 'Docker is not reachable. Start Docker Desktop (WSL integration).' >&2; exit 1; }
builder_info=$(docker buildx inspect "$BUILDER" 2>/dev/null) \
  || { echo "Buildx builder '$BUILDER' not found (see: docker buildx ls)." >&2; exit 1; }
[[ $builder_info == *"$PLATFORM"* ]] \
  || { echo "Buildx builder '$BUILDER' does not list $PLATFORM; ARM64 emulation is unavailable." >&2; exit 1; }

sha=$(git rev-parse HEAD)
# Unique tag per publication; never reuse or overwrite the tag production is running.
tag="sha-${sha:0:12}-$(date -u +%Y%m%dT%H%M%SZ)"
if [[ $mode == --build ]]; then
  image="site-api:local-arm64-${sha:0:12}"   # local-only name, so it cannot be mistaken for a published image
  output=()
else                                         # --publish, and --dry-run shows what --publish would run
  image="$IMAGE_REPO:$tag"
  output=(--push)
fi

build=(docker buildx build --builder "$BUILDER" --platform "$PLATFORM"
       --label "org.opencontainers.image.revision=$sha"
       --tag "$image" "${output[@]}" -)

echo "Source commit: $sha"
printf 'Command: git archive --format=tar HEAD:%q | ' "$CONTEXT_DIR"; printf '%q ' "${build[@]}"; printf '\n'

if [[ $mode == --dry-run ]]; then
  echo 'Dry run only. No image built or published.'; exit 0
fi

git archive --format=tar "HEAD:$CONTEXT_DIR" | "${build[@]}"

if [[ $mode == --build ]]; then
  printf '\nBuilt local image %s (%s). Nothing was pushed.\n' "$image" "$PLATFORM"; exit 0
fi

docker buildx imagetools inspect "$image"
printf '\nPublished image: %s\nIMAGE_TAG=%s\nSource commit: %s\n' "$image" "$tag" "$sha"
echo 'Production is unchanged. Follow README.md to activate this image on the Pi.'
