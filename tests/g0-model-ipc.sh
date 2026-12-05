#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
runner="$CORE.test/$CORE.ArchiveGateRunner"
admin(){
  adb shell am instrument -w -e typedIpc "$1" "$runner" | tee "artifacts/evidence/model-admin-$1.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/model-admin-$1.txt"
}
client(){
  local module="$1" mode="$2" label="$3" p="org.glukopapa.v4.lite.g0.$1"
  adb shell am instrument -w -e modelInput "$mode" "$p.test/$p.ResearchRunner" | tee "artifacts/evidence/model-$module-$label.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/model-$module-$label.txt"
}
admin seedModelInput
client m04 disabled initial
client m05 disabled initial
ui(){
  local module="$1" mode="$2" p="org.glukopapa.v4.lite.g0.$1"
  adb shell am instrument -w -e modelInputUi "$mode" "$p.test/$p.ResearchRunner" | tee "artifacts/evidence/model-ui-$module-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/model-ui-$module-$mode.txt"
}
ui m04 disabled
ui m05 disabled
admin enableModelInput
ui m04 enabled
ui m05 enabled
client m04 enabled read
client m05 enabled read
client m06 enabled denied
adb shell am force-stop "$CORE"
client m04 enabled restarted
client m05 enabled restarted
# Replace only the TEST M04 package with a genuinely different signing identity while the port is enabled.
adb uninstall org.glukopapa.v4.lite.g0.m04.test
adb uninstall org.glukopapa.v4.lite.g0.m04
adb install artifacts/m04-foreign.apk
adb install artifacts/m04-test-foreign.apk
client m04 foreign foreign-signer
grep -q 'INSTRUMENTATION_RESULT: detail=foreign signature denied' artifacts/evidence/model-m04-foreign-signer.txt
adb uninstall org.glukopapa.v4.lite.g0.m04.test
adb uninstall org.glukopapa.v4.lite.g0.m04
adb install artifacts/m04.apk
adb install artifacts/m04-test.apk
client m04 enabled restored
admin restoreModelInput
ui m04 restored
ui m05 restored
admin disableModelInput
ui m04 disabled
ui m05 disabled
client m04 disabled revoked
client m05 disabled revoked
admin cleanup
admin enableModelInput
client m04 missing no-database
client m05 missing no-database
admin cleanup
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db'"
echo 'PASS: default-off separate signature model port, caller-bound model, spoof/epoch denial, restart, revoke, M06 denied, cleanup'
