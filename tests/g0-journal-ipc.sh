#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
M01=org.glukopapa.v4.lite.g0.m01
CR="$CORE.test/$CORE.ArchiveGateRunner"
MR="$M01.test/$M01.ProbeRunner"
core_run() {
  adb shell am instrument -w "$@" "$CR" | tee artifacts/evidence/journal-core.txt
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/journal-core.txt
}
journal() {
  local label="$1"; shift
  adb shell am instrument -w -e journal yes "$@" "$MR" | tee "artifacts/evidence/journal-$label.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/journal-$label.txt"
}
adb shell am force-stop "$CORE"
core_run -e store journal_seed
journal trusted
grep -q 'INSTRUMENTATION_RESULT: count=501' artifacts/evidence/journal-trusted.txt
core_run -e registry disabled
journal disabled -e expected DENIED
grep -q 'INSTRUMENTATION_RESULT: actual=DENIED' artifacts/evidence/journal-disabled.txt
core_run -e registry enabled
journal reenabled
grep -q 'INSTRUMENTATION_RESULT: count=501' artifacts/evidence/journal-reenabled.txt
adb uninstall "$M01.test"
adb uninstall "$M01"
adb install artifacts/m01-foreign-signer.apk
adb install artifacts/m01-foreign-signer-test.apk
journal foreign -e expected DENIED
grep -q 'INSTRUMENTATION_RESULT: actual=DENIED' artifacts/evidence/journal-foreign.txt
adb uninstall "$M01.test"
adb uninstall "$M01"
adb install artifacts/m01-b.apk
adb install artifacts/m01-test.apk
adb shell am force-stop "$CORE"
core_run -e store journal_cleanup
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_store_synthetic.db && test ! -e databases/g0_store_synthetic.db-wal && test ! -e databases/g0_store_synthetic.db-shm && test ! -e databases/g0_store_synthetic.db-journal'"
echo 'PASS: synthetic CORE-to-M01 journal 501 unique facts, scope, replay denial, revoked and foreign denied, cleanup' | tee artifacts/evidence/journal-summary.txt
