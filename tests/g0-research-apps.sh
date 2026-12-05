#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb install artifacts/core.apk
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/research-core-before.txt
for module in m04 m05 m06; do
  package="org.glukopapa.v4.lite.g0.$module"
  adb install "artifacts/$module.apk"
  adb install "artifacts/$module-test.apk"
  adb shell am instrument -w "$package.test/$package.ResearchRunner" | tee "artifacts/evidence/$module-research.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/$module-research.txt"
done
test "$(sed -n 's/^INSTRUMENTATION_RESULT: uid=//p' artifacts/evidence/m0[456]-research.txt | cut -d: -f2- | tr -d '\r' | sort -u | wc -l)" -eq 3
adb shell dumpsys package "$CORE" | grep -E 'versionCode=|firstInstallTime=|lastUpdateTime=' > artifacts/evidence/research-core-after.txt
diff -u artifacts/evidence/research-core-before.txt artifacts/evidence/research-core-after.txt
echo 'PASS: three isolated research APKs, UNKNOWN only, no CORE access, distinct UIDs, CORE unchanged'
