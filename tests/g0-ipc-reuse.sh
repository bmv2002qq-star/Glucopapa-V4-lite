#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
M01=org.glukopapa.v4.lite.g0.m01
RUNNER="$M01.test/$M01.ProbeRunner"
mkdir -p artifacts/evidence
probe() {
  adb shell am instrument -w "$RUNNER" | tee "artifacts/evidence/ipc-$1.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/ipc-$1.txt"
}
probe before
adb uninstall "$M01.test"
adb uninstall "$M01"
adb install artifacts/m01-foreign-signer.apk
adb install artifacts/m01-foreign-signer-test.apk
adb shell am instrument -w -e expected DENIED "$RUNNER" | tee artifacts/evidence/ipc-foreign.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/ipc-foreign.txt
grep -q 'INSTRUMENTATION_RESULT: actual=DENIED' artifacts/evidence/ipc-foreign.txt
! grep -q 'INSTRUMENTATION_RESULT: marker=' artifacts/evidence/ipc-foreign.txt
adb uninstall "$M01.test"
adb uninstall "$M01"
adb install artifacts/m01-b.apk
adb install artifacts/m01-test.apk
probe after
a=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/ipc-before.txt | tr -d '\r')
b=$(sed -n 's/^INSTRUMENTATION_RESULT: marker=//p' artifacts/evidence/ipc-after.txt | tr -d '\r')
test -n "$a" && test "$a" = "$b"
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-ipc-final.txt
diff -u artifacts/evidence/core-before.txt artifacts/evidence/core-ipc-final.txt
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_store_synthetic.db && test ! -e databases/g0_store_synthetic.db-wal && test ! -e databases/g0_store_synthetic.db-shm && test ! -e databases/g0_store_synthetic.db-journal'"
echo 'PASS: Android policy IPC positive/negative, stable CORE and synthetic database removed' | tee artifacts/evidence/ipc-cleanup.txt
