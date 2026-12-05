#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
RUNNER="$CORE.test/$CORE.ArchiveGateRunner"
mkdir -p artifacts/evidence
for mode in seed verify; do
  adb shell am force-stop "$CORE"
  adb shell am instrument -w -e backup "$mode" "$RUNNER" | tee "artifacts/evidence/backup-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/backup-$mode.txt"
done
field(){ sed -n "s/^INSTRUMENTATION_RESULT: $1=//p" "artifacts/evidence/backup-$2.txt" | tr -d '\r'; }
a=$(field digest seed); b=$(field digest verify)
p=$(field pid seed); q=$(field pid verify)
test -n "$a" && test "$a" = "$b" && test -n "$p" && test -n "$q" && test "$p" != "$q"
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e no_backup/g0-private-backups/g0-snapshot.gpb'"
echo 'PASS: consistent backup, old snapshot retained, corruption denied, restart and replacement, cleanup'
