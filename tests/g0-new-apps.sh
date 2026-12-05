#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb install artifacts/core.apk
adb shell am start -W -n "$CORE/.MainActivity" | tee artifacts/evidence/core-start.txt
grep -q 'Status: ok' artifacts/evidence/core-start.txt
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-before.txt
for module in m02 m03; do
  package="org.glukopapa.v4.lite.g0.$module"
  adb install "artifacts/$module.apk"
  adb install "artifacts/$module-test.apk"
  adb shell am start -W -n "$package/.MainActivity" | tee "artifacts/evidence/$module-start.txt"
  grep -q 'Status: ok' "artifacts/evidence/$module-start.txt"
  adb shell am instrument -w "$package.test/$package.SmokeRunner" | tee "artifacts/evidence/$module-smoke.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/$module-smoke.txt"
done
a=$(sed -n 's/^INSTRUMENTATION_RESULT: uid=//p' artifacts/evidence/m02-smoke.txt | tr -d '\r')
b=$(sed -n 's/^INSTRUMENTATION_RESULT: uid=//p' artifacts/evidence/m03-smoke.txt | tr -d '\r')
test -n "$a" && test -n "$b" && test "$a" != "$b"
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/core-after.txt
diff -u artifacts/evidence/core-before.txt artifacts/evidence/core-after.txt
echo 'PASS: independent M02/M03 install, launch, UID isolation, same-signer M01 endpoint denial'
