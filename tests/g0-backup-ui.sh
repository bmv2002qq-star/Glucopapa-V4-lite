#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb shell am instrument -w -e backupUi yes "$CORE.test/$CORE.ArchiveGateRunner" | tee artifacts/evidence/backup-ui.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/backup-ui.txt
grep -q 'actual backup UI create inspect cancel stale deny confirmed restore' artifacts/evidence/backup-ui.txt
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e no_backup/g0-private-backups/g0-snapshot.gpb'"
