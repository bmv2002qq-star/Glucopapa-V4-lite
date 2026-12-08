#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
url="https://raw.githubusercontent.com/openaps/oref0/88cf032aa74ff25f69464a7d9cd601ee3940c0b3"
curl --proto '=https' -fsS --retry 2 "$url/lib/iob/calculate.js" -o "$work/upstream.js"
curl --proto '=https' -fsS --retry 2 "$url/LICENSE.txt" -o "$work/LICENSE.txt"
test "$(git hash-object "$work/upstream.js")" = 904e953f4d9091b7fefd1ff4ce09d8949eac53ed
test "$(git hash-object "$work/LICENSE.txt")" = 8c07445a16b245ef81566a2798e3a32aba4a99a0
node compare.cjs "$work/upstream.js" vectors.csv
