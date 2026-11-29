#!/usr/bin/env bash
set -euo pipefail
archive="$(realpath "${1:?Native archive required}")"
expected="${2:?Expected source commit required}"
[[ "$expected" =~ ^[0-9a-f]{40}$ ]]
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
payload="$root/app/build/generated/edupixel"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
tar -xzf "$archive" -C "$temp"
(
  cd "$temp"
  test "$(cat SOURCE_COMMIT)" = "$expected"
  sha256sum --strict --check SHA256SUMS
)
test -s "$temp/arm64-v8a/libedupixel.so"
test -s "$temp/public/index.html"
rm -rf "$payload"
mkdir -p "$payload/jniLibs/arm64-v8a" "$payload/assets/edupixel"
cp "$temp/arm64-v8a/libedupixel.so" "$payload/jniLibs/arm64-v8a/"
cp -a "$temp/public" "$payload/assets/edupixel/"
printf '%s\n' "$expected" > "$payload/assets/edupixel/build-id.txt"
echo "Prepared Android payload from $expected"
