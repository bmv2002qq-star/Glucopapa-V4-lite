#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
journal=org.glukopapa.v4.lite.g0.m01
mkdir -p artifacts/evidence
adb install artifacts/core.apk
adb install artifacts/m02.apk
adb install artifacts/m02-test.apk
adb install artifacts/m03.apk
adb install artifacts/m03-test.apk
core_runner="$CORE.test/$CORE.ArchiveGateRunner"
adb install artifacts/core-test.apk
adb install artifacts/m01.apk
adb install artifacts/m01-test.apk
admin(){
  adb shell am instrument -w -e typedIpc "$1" "$core_runner" | tee "artifacts/evidence/typed-admin-$1.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/typed-admin-$1.txt"
}
client(){
  local m="$1" mode="$2"; shift 2
  local p="org.glukopapa.v4.lite.g0.$m"
  adb shell am instrument -w -e typed "$mode" "$@" "$p.test/$p.SmokeRunner" | tee "artifacts/evidence/$m-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/$m-$mode.txt"
}
field(){ sed -n "s/^INSTRUMENTATION_RESULT: $1=//p" "$2" | tr -d "\r"; }
pages(){
  local mode="$1";shift
  adb shell am instrument -w -e pageMode "$mode" "$@" "$journal.test/$journal.ProbeRunner" | tee "artifacts/evidence/journal-pages-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/journal-pages-$mode.txt"
}
admin seed
admin seedChangeScope
pages changes-scope
scopeToken=$(field detail artifacts/evidence/journal-pages-changes-scope.txt)
admin restoreChangeScope
pages changes-restoredScope -e pageToken "$scopeToken"
admin cleanup
admin seed
client m02 submit
meal=$(field detail artifacts/evidence/m02-submit.txt)
test -n "$meal"
client m03 submit -e link "$meal"
injection=$(field detail artifacts/evidence/m03-submit.txt)
test -n "$injection"
admin seedCgm
pages changes-full
admin correctJournal
pages changes-corrected
correction(){
  adb shell am instrument -w -e correction "$1" -e injection "$injection" "$journal.test/$journal.ProbeRunner" | tee "artifacts/evidence/correction-ipc-$1.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/correction-ipc-$1.txt"
}
correction disabled
admin enableCorrection
correction seed
adb shell am force-stop "$CORE"
adb shell am force-stop "$journal"
correction verify
test "$(field detail artifacts/evidence/correction-ipc-seed.txt)" = "$(field detail artifacts/evidence/correction-ipc-verify.txt)"
admin disableCorrection
correction disabled
admin seedVoidIntent
voidfact=$(field detail artifacts/evidence/typed-admin-seedVoidIntent.txt)
test -n "$voidfact"
admin enableCorrection
for mode in prepare lostReceipt recover; do
  adb shell am force-stop "$journal"
  adb shell am force-stop "$CORE"
  adb shell am instrument -w -e voidIntent "$mode" -e meal "$voidfact" "$journal.test/$journal.ProbeRunner" | tee "artifacts/evidence/void-intent-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/void-intent-$mode.txt"
done
test "$(field detail artifacts/evidence/void-intent-prepare.txt)" = "$(field detail artifacts/evidence/void-intent-lostReceipt.txt)"
test "$(field detail artifacts/evidence/void-intent-prepare.txt)" = "$(field detail artifacts/evidence/void-intent-recover.txt)"
admin seedVoidUi
uifact=$(field detail artifacts/evidence/typed-admin-seedVoidUi.txt)
test -n "$uifact"
adb shell am instrument -w -e voidUi yes -e meal "$uifact" "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/void-ui.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/void-ui.txt
grep -q 'actual dialog cancel no write; confirmed void; matched receipt; refreshed revision' artifacts/evidence/void-ui.txt
admin cleanup
echo "PASS: focused journal preview"
