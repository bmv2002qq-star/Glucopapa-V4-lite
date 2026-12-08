#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
commit=3e828cd22bb24098ec0fff5dd4e208f9c3ae0934
url="https://raw.githubusercontent.com/LoopKit/LoopKit/$commit"
curl --proto '=https' --fail --silent --show-error "$url/LoopKit/CarbKit/CarbMath.swift" -o "$work/CarbMath.swift"
curl --proto '=https' --fail --silent --show-error "$url/LICENSE" -o "$work/LICENSE"
test "$(git hash-object "$work/CarbMath.swift")" = 1c3c42a4aa3264694ca83ef7d8489fa09dbe3bc1
grep -q 'MIT License' "$work/LICENSE"
# Extract verbatim from the pinned file: protocol/default methods and exact static curve.
# The licensed upstream file and its notice stay together in the throwaway runner.
{
  printf '%s\n' 'import Foundation'
  sed -n '33,106p;185,245p' "$work/CarbMath.swift"
} > "$work/StaticCarbMath.swift"
swiftc "$work/StaticCarbMath.swift" main.swift -o "$work/fixture"
"$work/fixture" vectors.csv
