#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
jar=lib/sqlite-jdbc-3.50.3.0.jar
tmp="$jar.tmp"
trap 'rm -f "$tmp"' EXIT
cat "$jar.part1" "$jar.part2" > "$tmp"
printf '%s  %s\n' 'a3f53a2aa15ae9425a9e793bbe9c8e5288febeb4b65ef5c1a4e80d4c2045cf08' "$tmp" | sha256sum --check --strict
mv "$tmp" "$jar"
