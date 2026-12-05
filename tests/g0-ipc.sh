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
adb shell am instrument -w "$RUNNER" | tee artifacts/evidence/trusted-before.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/trusted-before.txt
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-before.txt
adb uninstall "$M01.test"
adb uninstall "$M01"
adb install artifacts/m01-foreign.apk
adb install artifacts/m01-foreign-test.apk
adb shell am instrument -w -e expected DENIED "$RUNNER" | tee artifacts/evidence/foreign.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/foreign.txt
grep -q 'INSTRUMENTATION_RESULT: actual=DENIED' artifacts/evidence/foreign.txt
grep -Eiq 'INSTRUMENTATION_RESULT: reason=.*(Permission Denial|Module not authorized|SecurityException)' artifacts/evidence/foreign.txt
! grep -q 'INSTRUMENTATION_RESULT: marker=' artifacts/evidence/foreign.txt
adb uninstall "$M01.test"
adb uninstall "$M01"
adb install artifacts/m01-a.apk
adb install artifacts/m01-test.apk
adb shell am instrument -w "$RUNNER" | tee artifacts/evidence/trusted-after.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/trusted-after.txt
a=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/trusted-before.txt | tr -d '\r')
b=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/trusted-after.txt | tr -d '\r')
test -n "$a" && test "$a" = "$b"
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-after.txt
diff -u artifacts/evidence/core-before.txt artifacts/evidence/core-after.txt
echo 'PASS: foreign signer IPC denied, trusted client restored, CORE marker retained' | tee artifacts/evidence/summary.txt
