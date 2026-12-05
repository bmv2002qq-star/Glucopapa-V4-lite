#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
RUNNER="$CORE.test/$CORE.ArchiveGateRunner"
mkdir -p artifacts/evidence
for mode in seed verify; do
  adb shell am force-stop "$CORE"
  adb shell am instrument -w -e store "$mode" "$RUNNER" | tee "artifacts/evidence/store-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/store-$mode.txt"
done
field() { sed -n "s/^INSTRUMENTATION_RESULT: $1=//p" "artifacts/evidence/store-$2.txt" | tr -d '\r'; }
a=$(field digest seed); b=$(field digest verify)
p=$(field pid seed); q=$(field pid verify)
test -n "$a" && test "$a" = "$b" && test -n "$p" && test -n "$q" && test "$p" != "$q"
echo 'PASS: native SQLite rollback, scopes, durable receipt and retry across process restart'
