#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb shell am instrument -w -e modelInput yes "$CORE.test/$CORE.ArchiveGateRunner" | tee artifacts/evidence/model-input.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/model-input.txt
grep -q 'atomic snapshot; half-open interval; rapid only; correction; void; unknown; profile isolation' artifacts/evidence/model-input.txt
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e databases/g0_typed_fixture.db-wal && test ! -e databases/g0_typed_fixture.db-shm && test ! -e databases/g0_typed_fixture.db-journal'"
