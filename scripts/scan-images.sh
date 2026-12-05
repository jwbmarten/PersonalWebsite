#!/usr/bin/env bash
# Scans container images for known vulnerabilities with Trivy, entirely locally (D73).
#
#   bash scripts/scan-images.sh IMAGE [IMAGE...]
#   bash scripts/scan-images.sh --out DIR --severity CRITICAL,HIGH IMAGE...
#   bash scripts/scan-images.sh --platform linux/arm64 caddy:2-alpine   # one platform of a multi-platform image
#
# Two phases, so nothing about the images can leave this machine:
#   1. Database update, with network: Trivy downloads its public vulnerability and Java
#      databases into a local Docker volume (trivy-cache). Nothing about any image is sent.
#   2. Scan, without network: each image is exported with `docker save` into a private temporary
#      directory and scanned in a container started with --network none, with --offline-scan (no
#      lookups to identify dependencies), --skip-db-update, --disable-telemetry and
#      --skip-version-check. Images are never uploaded, and no package inventory is sent anywhere.
#
# IMAGE must exist in the local Docker image store (pull public images first; scan the ARM64
# release candidates under their local tags). Reports hold package inventories, so they go to a
# private directory (default ~/website-scans/<UTC time>, mode 700, files 600), never into Git.
# Prints, per image, the critical and high findings: package, installed and fixed versions, ID
# and title. Exit status 0 even with findings (they are for review); non-zero if a scan fails.
set -euo pipefail
umask 077

readonly TRIVY_IMAGE=aquasec/trivy:0.77.0
readonly CACHE_VOLUME=trivy-cache
out="$HOME/website-scans/$(date -u +%Y%m%dT%H%M%SZ)"
severity=CRITICAL,HIGH
platform=''

usage() { echo 'Usage: bash scripts/scan-images.sh [--out DIR] [--severity LIST] [--platform OS/ARCH] IMAGE [IMAGE...]' >&2; exit 2; }
while [[ $# -gt 0 && $1 == --* ]]; do
  case $1 in
    --out) [[ $# -ge 2 ]] || usage; out=$2; shift ;;
    --severity) [[ $# -ge 2 && $2 =~ ^[A-Z,]+$ ]] || usage; severity=$2; shift ;;
    --platform) [[ $# -ge 2 && $2 =~ ^[a-z0-9]+/[a-z0-9]+(/[a-z0-9]+)?$ ]] || usage; platform=$2; shift ;;
    *) usage ;;
  esac
  shift
done
[[ $# -ge 1 ]] || usage
for image in "$@"; do
  docker image inspect "$image" >/dev/null 2>&1 || { echo "scan-images: not in the local image store: $image" >&2; exit 2; }
done

mkdir -p "$out"
chmod 700 "$out"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
common=(--cache-dir /root/.cache/trivy --disable-telemetry --skip-version-check --quiet)

echo "Phase 1: updating Trivy's public databases (download only)"
docker run --rm -v "$CACHE_VOLUME:/root/.cache/trivy" "$TRIVY_IMAGE" image "${common[@]}" --download-db-only
docker run --rm -v "$CACHE_VOLUME:/root/.cache/trivy" "$TRIVY_IMAGE" image "${common[@]}" --download-java-db-only

echo "Phase 2: scanning without network (reports in $out)"
for image in "$@"; do
  name=$(tr -c 'A-Za-z0-9._-' '_' <<< "$image" | sed 's/_*$//')
  docker save ${platform:+--platform "$platform"} -o "$work/$name.tar" "$image"
  chmod 644 "$work/$name.tar"   # readable by the scanner's user inside the container
  # The report goes to stdout and is written here, so it is created by this user with mode 600.
  docker run --rm --network none \
    -v "$CACHE_VOLUME:/root/.cache/trivy" -v "$work:/scan:ro" \
    "$TRIVY_IMAGE" image "${common[@]}" --skip-db-update --skip-java-db-update --offline-scan \
    --scanners vuln --severity "$severity" --format json \
    --input "/scan/$name.tar" > "$out/$name.json"
  rm -f "$work/$name.tar"
  python3 -I - "$out/$name.json" "$image" <<'PY'
import json, sys
report, image = json.load(open(sys.argv[1])), sys.argv[2]
meta = report.get("Metadata", {}).get("OS") or {}
rows = []
for result in report.get("Results", []):
    for v in result.get("Vulnerabilities") or []:
        rows.append((v.get("Severity", "?"), v.get("PkgName", "?"), v.get("InstalledVersion", "?"),
                     v.get("FixedVersion") or "no fix", v.get("VulnerabilityID", "?"),
                     " ".join((v.get("Title") or "").split())[:90], result.get("Target", "")))
order = {"CRITICAL": 0, "HIGH": 1}
counts = {s: sum(1 for r in rows if r[0] == s) for s in ("CRITICAL", "HIGH")}
print(f"\n{image} ({meta.get('Family', '?')} {meta.get('Name', '')}): "
      f"{counts['CRITICAL']} critical, {counts['HIGH']} high")
for r in sorted(set(rows), key=lambda r: (order.get(r[0], 9), r[1], r[4])):
    print(f"  {r[0]:<8} {r[1]} {r[2]} -> {r[3]}  {r[4]}  {r[5]}")
PY
done
