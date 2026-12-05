#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb shell am instrument -w -e restorePreparation yes "$CORE.test/$CORE.ArchiveGateRunner" | tee artifacts/evidence/restore-preparation.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/restore-preparation.txt
grep -q 'before/after candidate; monotonic generation; stale plan; receipt digests; live unchanged' artifacts/evidence/restore-preparation.txt
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e no_backup/g0-private-backups/g0-snapshot.gpb'"
