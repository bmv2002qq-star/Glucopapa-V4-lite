#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb install artifacts/core.apk
adb install artifacts/core-test.apk
runner="$CORE.test/$CORE.ArchiveGateRunner"
inventory(){
  adb shell am instrument -w -e inventory "$1" "$runner" | tee "artifacts/evidence/full-inventory-$2.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/full-inventory-$2.txt"
}
inventory 'M01:ABSENT,M02:ABSENT,M03:ABSENT,M04:ABSENT,M05:ABSENT,M06:ABSENT' empty
for module in m01 m02 m03; do adb install "artifacts/$module.apk"; done
inventory 'M01:INSTALLED,M02:INSTALLED,M03:INSTALLED,M04:ABSENT,M05:ABSENT,M06:ABSENT' recording
moduleGate(){
  adb push "$1" /data/local/tmp/g0-candidate.apk
  adb shell "am instrument -w -e expected '$2' -e expectedPackage '$3' $runner" | tee "artifacts/evidence/research-gate-$4.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/research-gate-$4.txt"
}
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/research-core-before.txt
for module in m04 m05 m06; do
  package="org.glukopapa.v4.lite.g0.$module"
  moduleGate "artifacts/$module.apk" ACCEPT "$package" "$module-absent"
  moduleGate artifacts/core.apk 'Unexpected package' "$package" "$module-wrong"
  adb install "artifacts/$module.apk"
  moduleGate "artifacts/$module.apk" 'Not a trusted forward update' "$package" "$module-same"
  adb install "artifacts/$module-test.apk"
  adb shell am instrument -w "$package.test/$package.ResearchRunner" | tee "artifacts/evidence/$module-research.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/$module-research.txt"
done
test "$(sed -n 's/^INSTRUMENTATION_RESULT: uid=//p' artifacts/evidence/m0[456]-research.txt | cut -d: -f2- | tr -d '\r' | sort -u | wc -l)" -eq 3
inventory 'M01:INSTALLED,M02:INSTALLED,M03:INSTALLED,M04:INSTALLED,M05:INSTALLED,M06:INSTALLED' all
adb shell am start -W -n "$CORE/.MainActivity" | tee artifacts/evidence/full-core-start.txt
grep -q 'Status: ok' artifacts/evidence/full-core-start.txt
adb shell rm -f /data/local/tmp/g0-candidate.apk
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/research-core-after.txt
diff -u artifacts/evidence/research-core-before.txt artifacts/evidence/research-core-after.txt
echo 'PASS: three isolated research APKs, UNKNOWN only, no CORE access, distinct UIDs, CORE unchanged'
