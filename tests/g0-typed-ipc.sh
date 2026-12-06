#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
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
field(){ sed -n "s/^INSTRUMENTATION_RESULT: $1=//p" "$2" | tr -d '\r'; }
client m02 disabled
inventory(){
  adb shell am instrument -w -e inventory "$1" "$core_runner" | tee "artifacts/evidence/inventory-$2.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/inventory-$2.txt"
}
inventory 'M01:INSTALLED,M02:INSTALLED,M03:INSTALLED,M04:ABSENT,M05:ABSENT,M06:ABSENT' trusted
moduleGate(){
  adb push "$1" /data/local/tmp/g0-candidate.apk
  adb shell "am instrument -w -e expected '$2' -e expectedPackage '$3' $core_runner" | tee "artifacts/evidence/module-gate-$4.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/module-gate-$4.txt"
}
moduleGate artifacts/m02.apk 'Not a trusted forward update' org.glukopapa.v4.lite.g0.m02 same-m02
moduleGate artifacts/m03.apk 'Unexpected package' org.glukopapa.v4.lite.g0.m02 wrong-module
moduleGate artifacts/core.apk 'Unexpected package' org.glukopapa.v4.lite.g0.core core-forbidden
admin seed
client m02 settingsAbsent
client m03 settingsAbsent
client m02 negative
client m03 negative
client m02 submit
meal=$(field detail artifacts/evidence/m02-submit.txt)
test -n "$meal"
adb shell am force-stop org.glukopapa.v4.lite.g0.m02
adb shell am force-stop "$CORE"
client m02 recover
test "$meal" = "$(field detail artifacts/evidence/m02-recover.txt)"
test "$(field pid artifacts/evidence/m02-submit.txt)" != "$(field pid artifacts/evidence/m02-recover.txt)"
client m03 submit -e link "$meal"
injection=$(field detail artifacts/evidence/m03-submit.txt)
test -n "$injection"
adb shell am force-stop org.glukopapa.v4.lite.g0.m03
adb shell am force-stop "$CORE"
client m03 recover
test "$injection" = "$(field detail artifacts/evidence/m03-recover.txt)"
test "$(field pid artifacts/evidence/m03-submit.txt)" != "$(field pid artifacts/evidence/m03-recover.txt)"
admin disable
client m02 disabled
admin enable
admin seedCgm
admin verify
journal=org.glukopapa.v4.lite.g0.m01
adb shell am instrument -w -e typedJournal yes -e meal "$meal" -e injection "$injection" "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/typed-journal.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/typed-journal.txt
grep -q '5 unified records; linked facts; CGM quality preserved; writer denied' artifacts/evidence/typed-journal.txt
p=org.glukopapa.v4.lite.g0.m02
adb uninstall "$p.test"
adb uninstall "$p"
inventory 'M01:INSTALLED,M02:ABSENT,M03:INSTALLED,M04:ABSENT,M05:ABSENT,M06:ABSENT' absent
moduleGate artifacts/m02.apk ACCEPT org.glukopapa.v4.lite.g0.m02 absent-m02
moduleGate artifacts/m02-foreign.apk 'Unexpected signer' org.glukopapa.v4.lite.g0.m02 foreign-m02
adb install artifacts/m02-foreign.apk
adb install artifacts/m02-test-foreign.apk
client m02 denied
inventory 'M01:INSTALLED,M02:UNTRUSTED,M03:INSTALLED,M04:ABSENT,M05:ABSENT,M06:ABSENT' foreign
adb uninstall "$p.test"
adb uninstall "$p"
# Reinstall through actual module picker; CORE must keep the earlier facts and installation stamp.
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/module-core-before.txt
python3 tests/g0-file-ui.py --module m02 --apk artifacts/m02.apk --version 1 | tee artifacts/evidence/file-ui-m02.txt
grep -q 'PASS: actual SAF selection and Android confirmation installed M02 v1' artifacts/evidence/file-ui-m02.txt
adb install artifacts/m02-test.apk
p3=org.glukopapa.v4.lite.g0.m03
adb uninstall "$p3.test"
adb uninstall "$p3"
inventory 'M01:INSTALLED,M02:INSTALLED,M03:ABSENT,M04:ABSENT,M05:ABSENT,M06:ABSENT' absent-m03
moduleGate artifacts/m03.apk ACCEPT "$p3" absent-m03
python3 tests/g0-file-ui.py --module m03 --apk artifacts/m03.apk --version 1 | tee artifacts/evidence/file-ui-m03.txt
grep -q 'PASS: actual SAF selection and Android confirmation installed M03 v1' artifacts/evidence/file-ui-m03.txt
adb install artifacts/m03-test.apk
inventory 'M01:INSTALLED,M02:INSTALLED,M03:INSTALLED,M04:ABSENT,M05:ABSENT,M06:ABSENT' restored
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/module-core-after.txt
diff -u artifacts/evidence/module-core-before.txt artifacts/evidence/module-core-after.txt
admin verify
pages(){
  local mode="$1";shift
  adb shell am instrument -w -e pageMode "$mode" "$@" "$journal.test/$journal.ProbeRunner" | tee "artifacts/evidence/journal-pages-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/journal-pages-$mode.txt"
}
pages full
pages changes-full
pages changes-revokedToken
changeRevoked=$(field detail artifacts/evidence/journal-pages-changes-revokedToken.txt)
pages revokedToken
revokedToken=$(field detail artifacts/evidence/journal-pages-revokedToken.txt)
admin disableJournal
admin enableJournal
pages revokedDenied -e pageToken "$revokedToken"
pages changes-denied -e pageToken "$changeRevoked"
pages changes-restartToken
changeRestart=$(field detail artifacts/evidence/journal-pages-changes-restartToken.txt)
pages restartToken
restartToken=$(field detail artifacts/evidence/journal-pages-restartToken.txt)
adb shell am force-stop "$CORE"
pages restartDenied -e pageToken "$restartToken"
pages changes-denied -e pageToken "$changeRestart"
pages changes-staleToken
changeStale=$(field detail artifacts/evidence/journal-pages-changes-staleToken.txt)
pages staleToken
staleToken=$(field detail artifacts/evidence/journal-pages-staleToken.txt)
admin correctJournal
pages staleDenied -e pageToken "$staleToken"
pages changes-denied -e pageToken "$changeStale"
pages corrected
pages changes-corrected
adb shell am force-stop "$CORE"
adb shell am force-stop "$journal"
adb shell am instrument -w -e correctedJournal yes -e meal "$meal" -e injection "$injection" "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/corrected-journal.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/corrected-journal.txt
grep -q 'VOIDED excluded from totals; replacement counted once; legacy denied' artifacts/evidence/corrected-journal.txt
adb shell am instrument -w -e journalUi yes "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/journal-ui.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/journal-ui.txt
grep -q 'actual activity; corrected and voided rows; date navigation; empty day; refresh' artifacts/evidence/journal-ui.txt
admin disableJournal
pages disabled
pages changes-disabled
adb shell am instrument -w -e journalUi yes -e expected DENIED "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/journal-ui-denied.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/journal-ui-denied.txt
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
adb shell am instrument -w -e correctionDetail yes -e meal "$meal" -e injection "$injection" "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/correction-detail.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/correction-detail.txt
grep -q 'version-pinned detail; complete meal lines; latest historical payload; wrong epoch/version rejected; no write' artifacts/evidence/correction-detail.txt
admin seedReplacement
replacement=$(field detail artifacts/evidence/typed-admin-seedReplacement.txt)
test -n "$replacement"
adb shell am instrument -w -e replacementIpc yes -e meal "${replacement%%:*}" -e injection "${replacement#*:}" "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/replacement-ipc.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/replacement-ipc.txt
grep -q 'historical replacements; canonical receipt; replay; stale denied; nulls and links retained' artifacts/evidence/replacement-ipc.txt
for mode in prepare lostReceipt recover; do
  adb shell am force-stop "$journal"
  adb shell am force-stop "$CORE"
  adb shell am instrument -w -e replacementIntent "$mode" -e meal "${replacement%%:*}" "$journal.test/$journal.ProbeRunner" | tee "artifacts/evidence/replacement-intent-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/replacement-intent-$mode.txt"
done
test "$(field detail artifacts/evidence/replacement-intent-prepare.txt)" = "$(field detail artifacts/evidence/replacement-intent-lostReceipt.txt)"
test "$(field detail artifacts/evidence/replacement-intent-prepare.txt)" = "$(field detail artifacts/evidence/replacement-intent-recover.txt)"
adb shell am instrument -w -e historicalEditor yes -e meal "${replacement%%:*}" "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/historical-editor.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/historical-editor.txt
grep -q 'actual editor cancel; explicit recorded value; unknown preserved; receipt and refresh' artifacts/evidence/historical-editor.txt
recordUi(){
  local m="$1";shift
  local p="org.glukopapa.v4.lite.g0.$m"
  adb shell am instrument -w -e recordUi yes "$@" "$p.test/$p.SmokeRunner" | tee "artifacts/evidence/record-ui-$m.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/record-ui-$m.txt"
}
recordUi m02
uiMeal=$(field detail artifacts/evidence/record-ui-m02.txt)
test -n "$uiMeal"
recordUi m03 -e link "$uiMeal"
uiInjection=$(field detail artifacts/evidence/record-ui-m03.txt)
test -n "$uiInjection"
adb shell am force-stop "$CORE"
adb shell am force-stop "$journal"
adb shell am instrument -w -e uiRecordJournal yes -e meal "$uiMeal" -e injection "$uiInjection" "$journal.test/$journal.ProbeRunner" | tee artifacts/evidence/ui-record-journal.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/ui-record-journal.txt
grep -q 'two UI facts, one each, linked, revision 20' artifacts/evidence/ui-record-journal.txt
admin cleanup
admin seedChart
adb shell am instrument -w -e cgmDashboard yes "$core_runner" | tee artifacts/evidence/cgm-dashboard.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/cgm-dashboard.txt
grep -q 'actual CGM activity; four points; three segments; unknown and interval gaps; source separation; empty day' artifacts/evidence/cgm-dashboard.txt
admin cleanup
admin seed
admin restoreRecordingEmpty
recordEpoch(){
  local m="$1" mode="$2" p="org.glukopapa.v4.lite.g0.$1"
  adb shell am instrument -w -e recordEpoch "$mode" "$p.test/$p.SmokeRunner" | tee "artifacts/evidence/record-epoch-$m-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/record-epoch-$m-$mode.txt"
}
recordEpoch m02 stale
recordEpoch m03 stale
recordUi m02
restoredMeal=$(field detail artifacts/evidence/record-ui-m02.txt)
recordUi m03 -e link "$restoredMeal"
recordEpoch m02 pending
recordEpoch m03 pending
adb shell am force-stop org.glukopapa.v4.lite.g0.m02
adb shell am force-stop org.glukopapa.v4.lite.g0.m03
recordEpoch m02 recover
recordEpoch m03 recover
admin verifyRecordingEpoch
admin cleanup
admin seed
admin seedChangeScope
pages changes-scope
scopeToken=$(field detail artifacts/evidence/journal-pages-changes-scope.txt)
admin restoreChangeScope
pages changes-restoredScope -e pageToken "$scopeToken"
admin cleanup
admin seedModelInput
admin enable
client m02 settingsPresent
admin disable
client m02 settingsDisabled
admin cleanup
admin enable
client m02 settingsMissing
admin cleanup
adb shell rm -f /data/local/tmp/g0-candidate.apk
adb shell pm clear "$journal"
client m02 disabled
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e databases/g0_typed_fixture.db-wal && test ! -e databases/g0_typed_fixture.db-shm && test ! -e databases/g0_typed_fixture.db-journal'"
adb shell pm clear org.glukopapa.v4.lite.g0.m02
adb shell pm clear org.glukopapa.v4.lite.g0.m03
echo 'PASS: real M02/M03 IPC, linked facts, durable intents, scoped denial, foreign signer denial, cleanup'
