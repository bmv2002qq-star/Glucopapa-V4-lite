#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
adb shell am instrument -w -e sourceNoPin yes "$CORE.test/$CORE.ArchiveGateRunner" | tee artifacts/evidence/source-no-pin.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/source-no-pin.txt
echo 'PASS: Android provider binding refuses missing pin without source query'
