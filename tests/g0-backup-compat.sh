#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb shell am instrument -w -e backupCompat yes "$CORE.test/$CORE.ArchiveGateRunner" | tee artifacts/evidence/backup-compat.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/backup-compat.txt
grep -q 'v4 live migration; v4 private package; unsupported and wrong schema denied; restore; source unchanged; v5 backup' artifacts/evidence/backup-compat.txt
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db && test ! -e no_backup/g0-private-backups/g0-snapshot.gpb'"
