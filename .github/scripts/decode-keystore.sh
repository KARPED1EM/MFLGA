#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
  printf 'usage: %s <base64-env-name> <output-keystore>\n' "$0" >&2
  exit 2
fi

secret_env=$1
output=$2
encoded="${!secret_env:-}"

if [[ -z "$encoded" ]]; then
  printf '%s is required\n' "$secret_env" >&2
  exit 1
fi

encoded="$(printf '%s' "$encoded" | tr -d '[:space:]')"
encoded="${encoded//-/+}"
encoded="${encoded//_//}"

case $((${#encoded} % 4)) in
  0) ;;
  2) encoded+='==' ;;
  3) encoded+='=' ;;
  *) printf '%s is not valid Base64\n' "$secret_env" >&2; exit 1 ;;
esac

mkdir -p "$(dirname "$output")"
temporary="$output.tmp"
trap 'rm -f "$temporary"' EXIT

if ! printf '%s' "$encoded" | base64 --decode > "$temporary" 2>/dev/null; then
  printf '%s is not valid Base64\n' "$secret_env" >&2
  exit 1
fi

chmod 600 "$temporary"
test -s "$temporary"
mv "$temporary" "$output"
