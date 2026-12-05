#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
RUNNER="$CORE.test/$CORE.ArchiveGateRunner"
mkdir -p artifacts/evidence
for mode in seed verify; do
  adb shell am force-stop "$CORE"
  adb shell am instrument -w -e store "$mode" "$RUNNER" | tee "artifacts/evidence/store-$mode.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/store-$mode.txt"
done
field() { sed -n "s/^INSTRUMENTATION_RESULT: $1=//p" "artifacts/evidence/store-$2.txt" | tr -d '\r'; }
a=$(field digest seed); b=$(field digest verify)
p=$(field pid seed); q=$(field pid verify)
test -n "$a" && test "$a" = "$b" && test -n "$p" && test -n "$q" && test "$p" != "$q"
echo 'PASS: native SQLite rollback, scopes, durable receipt and retry across process restart'

adb shell am force-stop "$CORE"
adb shell am instrument -w -e store read "$RUNNER" | tee artifacts/evidence/store-read.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/store-read.txt
echo 'PASS: scoped read pages, cursor identity, expiry, stale and restore epoch'
adb logcat -c
for mode in crash_prepare crash_before crash_after crash_verify; do
  adb shell am force-stop "$CORE"
  if [[ "$mode" == crash_before || "$mode" == crash_after ]]; then
    timeout 60 adb shell am instrument -w -e store "$mode" "$RUNNER" > "artifacts/evidence/store-$mode.txt" 2>&1 || status=$?
    test "${status:-0}" != 124
    ! grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/store-$mode.txt"
    unset status
  else
    adb shell am instrument -w -e store "$mode" "$RUNNER" | tee "artifacts/evidence/store-$mode.txt"
    grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/store-$mode.txt"
  fi
done
adb logcat -d -s G0CrashProof:I '*:S' > artifacts/evidence/store-crash-log.txt
grep -q 'before_commit pid=' artifacts/evidence/store-crash-log.txt
grep -q 'after_commit pid=' artifacts/evidence/store-crash-log.txt
before=$(sed -n 's/.*before_commit pid=\([0-9]*\).*/\1/p' artifacts/evidence/store-crash-log.txt | tail -1)
after=$(sed -n 's/.*after_commit pid=\([0-9]*\).*/\1/p' artifacts/evidence/store-crash-log.txt | tail -1)
verify=$(field pid crash_verify)
digest=$(sed -n 's/.*after_commit pid=[0-9]* digest=\([a-f0-9]*\).*/\1/p' artifacts/evidence/store-crash-log.txt | tail -1)
test -n "$before" && test -n "$after" && test -n "$verify" && test "$before" != "$after" && test "$after" != "$verify"
test -n "$digest" && test "$digest" = "$(field digest crash_verify)"
echo 'PASS: real process death before/after commit, recovered receipt and no duplicate'
