#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
M01=org.glukopapa.v4.lite.g0.m01
RUNNER="$M01.test/$M01.ProbeRunner"
mkdir -p artifacts/evidence
adb install artifacts/core.apk
adb shell am start -W -n "$CORE/.MainActivity" | tee artifacts/evidence/core-start.txt
grep -q 'Status: ok' artifacts/evidence/core-start.txt
adb install artifacts/m01-a.apk
adb install artifacts/m01-test.apk
adb shell am instrument -w "$RUNNER" | tee artifacts/evidence/a.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/a.txt
grep -q 'INSTRUMENTATION_RESULT: moduleVersion=1' artifacts/evidence/a.txt
grep -q 'INSTRUMENTATION_RESULT: coreVersion=1' artifacts/evidence/a.txt
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-before.txt
adb shell dumpsys package "$M01" | grep firstInstallTime= > artifacts/evidence/m01-before.txt
adb shell content query --uri "content://$CORE.probe/marker" > artifacts/evidence/foreign.txt 2>&1 || true
grep -Eiq 'permission denial|securityexception|permission.*denied' artifacts/evidence/foreign.txt
adb install artifacts/core-test.apk
gate() {
  local apk="$1" expected="$2" label="$3"
  adb push "$apk" /data/local/tmp/g0-candidate.apk
  adb shell "am instrument -w -e expected '$expected' $CORE.test/$CORE.ArchiveGateRunner" | tee "artifacts/evidence/gate-$label.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/gate-$label.txt"
}
gate artifacts/m01-b.apk ACCEPT forward
gate artifacts/m01-a.apk 'Not a trusted forward update' same
gate artifacts/core.apk 'Unexpected package' foreign
gate artifacts/m01-foreign-signer.apk 'Unexpected signer' foreign-signer
gate artifacts/m01-incompatible.apk 'Incompatible API' incompatible
adb install -r artifacts/m01-b.apk
gate artifacts/m01-a.apk 'Not a trusted forward update' downgrade
adb shell rm -f /data/local/tmp/g0-candidate.apk
adb shell am instrument -w "$RUNNER" | tee artifacts/evidence/b.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/b.txt
grep -q 'INSTRUMENTATION_RESULT: moduleVersion=2' artifacts/evidence/b.txt
grep -q 'INSTRUMENTATION_RESULT: coreVersion=1' artifacts/evidence/b.txt
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-after.txt
adb shell dumpsys package "$M01" | grep firstInstallTime= > artifacts/evidence/m01-after.txt
diff -u artifacts/evidence/core-before.txt artifacts/evidence/core-after.txt
diff -u artifacts/evidence/m01-before.txt artifacts/evidence/m01-after.txt
a=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/a.txt | tr -d '\r')
b=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/b.txt | tr -d '\r')
test -n "$a" && test "$a" = "$b"
echo 'PASS: A→B, marker unchanged, CORE not updated, shell denied' | tee artifacts/evidence/summary.txt

registry() {
  adb shell am instrument -w -e registry "$1" "$CORE.test/$CORE.ArchiveGateRunner" | tee "artifacts/evidence/registry-$1.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/registry-$1.txt"
}
denied() {
  adb shell am instrument -w -e expected DENIED "$RUNNER" | tee "artifacts/evidence/$1.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/$1.txt"
  grep -q 'INSTRUMENTATION_RESULT: actual=DENIED' "artifacts/evidence/$1.txt"
  grep -q "$2" "artifacts/evidence/$1.txt"
}
registry disabled
denied disabled 'Module not authorized or disabled'
registry enabled
adb shell am instrument -w "$RUNNER" | tee artifacts/evidence/re-enabled.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/re-enabled.txt
c=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/re-enabled.txt | tr -d '\r')
test "$a" = "$c"
adb install -r artifacts/m01-incompatible.apk
denied sideload-incompatible 'Incompatible module API'
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-final.txt
diff -u artifacts/evidence/core-before.txt artifacts/evidence/core-final.txt
echo 'PASS: registry disable/re-enable, marker retained, incompatible sideload denied' | tee -a artifacts/evidence/summary.txt

# Separate fresh M01 installation for real SAF/PackageInstaller test; CORE remains unchanged.
adb uninstall "$M01.test"
adb uninstall "$M01"
adb install artifacts/m01-a.apk
adb install artifacts/m01-test.apk
python3 tests/g0-file-ui.py | tee artifacts/evidence/file-ui.txt
grep -q 'PASS: actual SAF selection' artifacts/evidence/file-ui.txt
adb shell am instrument -w "$RUNNER" | tee artifacts/evidence/file-ui-probe.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/file-ui-probe.txt
grep -q 'INSTRUMENTATION_RESULT: moduleVersion=2' artifacts/evidence/file-ui-probe.txt
d=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/file-ui-probe.txt | tr -d '\r')
test "$a" = "$d"
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-file-final.txt
diff -u artifacts/evidence/core-before.txt artifacts/evidence/core-file-final.txt
echo 'PASS: file UI update with CORE unchanged and marker retained' | tee -a artifacts/evidence/summary.txt
