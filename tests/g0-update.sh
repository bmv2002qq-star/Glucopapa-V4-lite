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
adb install -r artifacts/m01-b.apk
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
