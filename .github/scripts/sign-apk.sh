#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 6 ]]; then
  printf 'usage: %s <input> <output> <keystore> <alias> <store-password-env> <key-password-env>\n' "$0" >&2
  exit 2
fi

input=$1
output=$2
keystore=$3
alias=$4
store_password_env=$5
key_password_env=$6
build_tools="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?ANDROID_HOME or ANDROID_SDK_ROOT is required}}/build-tools/36.0.0"
zipalign="$build_tools/zipalign"
apksigner="$build_tools/apksigner"
aligned="$output.aligned.apk"

test -f "$input"
test -f "$keystore"
test -x "$zipalign"
test -x "$apksigner"
if [[ -z "$alias" ]]; then
  printf 'key alias is required\n' >&2
  exit 1
fi
if [[ -z "${!store_password_env:-}" ]]; then
  printf '%s is required\n' "$store_password_env" >&2
  exit 1
fi
if [[ -z "${!key_password_env:-}" ]]; then
  printf '%s is required\n' "$key_password_env" >&2
  exit 1
fi
mkdir -p "$(dirname "$output")"
trap 'rm -f "$aligned"' EXIT

"$zipalign" -f -p 4 "$input" "$aligned"
"$apksigner" sign \
  --ks "$keystore" \
  --ks-key-alias "$alias" \
  --ks-pass "env:$store_password_env" \
  --key-pass "env:$key_password_env" \
  --out "$output" \
  "$aligned"
"$apksigner" verify --verbose --print-certs "$output"
