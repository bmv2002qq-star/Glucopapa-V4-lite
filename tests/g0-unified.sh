#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
RUNNER="$CORE.test/$CORE.ArchiveGateRunner"
for mode in seed verify; do
  adb shell am force-stop "$CORE"
  adb shell am instrument -w -e unified "$mode" "$RUNNER" | tee "artifacts/evidence/unified-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/unified-$mode.txt"
done
field(){ sed -n "s/^INSTRUMENTATION_RESULT: $1=//p" "artifacts/evidence/unified-$2.txt" | tr -d '\r'; }
a=$(field digest seed); b=$(field digest verify)
p=$(field pid seed); q=$(field pid verify)
test -n "$a" && test "$a" = "$b" && test -n "$p" && test -n "$q" && test "$p" != "$q"
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e databases/g0_typed_fixture.db-wal && test ! -e databases/g0_typed_fixture.db-shm && test ! -e databases/g0_typed_fixture.db-journal'"
echo 'PASS: unified synthetic SQLite revision CGM/meal/injection, v1 migration, original receipt, epoch denial, restart cleanup'
