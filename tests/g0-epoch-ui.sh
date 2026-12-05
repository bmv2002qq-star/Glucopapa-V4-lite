#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb shell am instrument -w -e epochUi yes "$CORE.test/$CORE.ArchiveGateRunner" | tee artifacts/evidence/epoch-ui.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/epoch-ui.txt
grep -q 'restored epoch settings stale write denied explicit reload and new edit; CGM current generation' artifacts/evidence/epoch-ui.txt
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e no_backup/g0-private-backups/g0-snapshot.gpb'"
