#!/usr/bin/env bash
# Sets one secret in one or more env files without ever displaying it (docs/release-runbook.md).
#
#   bash scripts/env-set-secret.sh KEY FILE [FILE...]              # generate 32 random bytes (hex)
#   bash scripts/env-set-secret.sh --stdin KEY FILE [FILE...]      # read the value from stdin
#   bash scripts/env-set-secret.sh --replace KEY FILE [FILE...]    # replace an existing value
#   bash scripts/env-set-secret.sh --status KEY FILE [FILE...]     # say whether it is set; no change
#
# Every FILE gets the same value: the website's .env and Memorycard's .env.prod share
# MEMORYCARD_INGEST_TOKEN this way. Running it twice is safe: a key that is already set (non-empty)
# in any FILE is refused, with nothing changed, unless --replace is given. An empty KEY= line is
# filled in. With --replace, every line for KEY is replaced by one line, in place of the first.
#
# Safety: the value never appears in the output, in a command line (ps), or in a temporary file
# outside the target's directory. Each file is rewritten through a temporary file with mode 600 in
# the same directory and renamed over the original, so it ends up mode 600 and is never half
# written. Make a backup first (cp -p FILE FILE.bak-<date>, mode 600) if the runbook says so.
# With --stdin the value must be one line of at least 32 printable characters without spaces,
# quotes, '$', '#' or backslashes, so that Docker Compose reads it literally.
set -euo pipefail
umask 077

usage() {
  echo 'Usage: bash scripts/env-set-secret.sh [--stdin] [--replace | --status] KEY FILE [FILE...]' >&2
  exit 2
}

from_stdin=false replace=false status=false
while [[ $# -gt 0 && $1 == --* ]]; do
  case $1 in
    --stdin) from_stdin=true ;;
    --replace) replace=true ;;
    --status) status=true ;;
    *) usage ;;
  esac
  shift
done
[[ $# -ge 2 ]] || usage
$status && { $replace || $from_stdin; } && usage
key=$1; shift
files=("$@")
[[ $key =~ ^[A-Z_][A-Z0-9_]*$ ]] || { echo "env-set-secret: not a variable name: $key" >&2; exit 2; }

# current_state FILE: "missing" (no line), "empty" (KEY= with no value) or "set".
current_state() {
  local line state=missing
  while IFS= read -r line || [[ -n $line ]]; do
    if [[ $line =~ ^[[:space:]]*(export[[:space:]]+)?${key}[[:space:]]*=(.*)$ ]]; then
      local value=${BASH_REMATCH[2]}
      value=${value%$'\r'}
      if [[ -n ${value//[[:space:]\"\']/} ]]; then state=set; elif [[ $state == missing ]]; then state=empty; fi
    fi
  done < "$1"
  echo "$state"
}

for file in "${files[@]}"; do
  [[ -f $file && ! -L $file ]] || { echo "env-set-secret: not a regular file: $file" >&2; exit 2; }
  [[ -r $file && -w $file ]] || { echo "env-set-secret: cannot read and write: $file" >&2; exit 2; }
done

if $status; then
  for file in "${files[@]}"; do
    printf '%s: %s is %s (mode %s)\n' "$file" "$key" "$(current_state "$file")" "$(stat -c %a "$file")"
  done
  exit 0
fi

if ! $replace; then
  refused=false
  for file in "${files[@]}"; do
    if [[ $(current_state "$file") == set ]]; then
      echo "env-set-secret: $key is already set in $file (use --replace to change it)" >&2
      refused=true
    fi
  done
  $refused && { echo 'env-set-secret: nothing was changed' >&2; exit 3; }
fi

if $from_stdin; then
  [[ -t 0 ]] && echo "Enter the value for $key (not shown):" >&2
  IFS= read -rs value || true
  [[ -t 0 ]] && echo >&2
  if [[ ${#value} -lt 32 || ! $value =~ ^[[:graph:]]+$ || $value =~ [\"\'\$#\\] ]]; then
    unset value
    echo 'env-set-secret: the value must be at least 32 printable characters without spaces, quotes, $, # or \' >&2
    exit 2
  fi
else
  value=$(openssl rand -hex 32 2>/dev/null) || value=$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')
  [[ ${#value} -eq 64 ]] || { echo 'env-set-secret: could not generate a value' >&2; exit 1; }
fi

# Write every temporary file first, then rename them all, so a failure changes nothing.
temps=()
cleanup() { [[ ${#temps[@]} -eq 0 ]] || rm -f "${temps[@]}"; }
trap cleanup EXIT
for file in "${files[@]}"; do
  temp=$(mktemp "$(dirname "$file")/.env-set-secret.XXXXXX")
  temps+=("$temp")
  chmod 600 "$temp"
  written=false
  while IFS= read -r line || [[ -n $line ]]; do
    if [[ $line =~ ^[[:space:]]*(export[[:space:]]+)?${key}[[:space:]]*= ]]; then
      $written || printf '%s=%s\n' "$key" "$value"
      written=true
    else
      printf '%s\n' "$line"
    fi
  done < "$file" > "$temp"
  $written || printf '%s=%s\n' "$key" "$value" >> "$temp"
done
unset value

for i in "${!files[@]}"; do
  mv -f "${temps[$i]}" "${files[$i]}"
  echo "env-set-secret: $key set in ${files[$i]} (mode 600)"
done
temps=()
