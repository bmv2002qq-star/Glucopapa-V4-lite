#!/usr/bin/env bash
set -euo pipefail
CORE=org.glukopapa.v4.lite.g0.core
mkdir -p artifacts/evidence
adb shell am instrument -w -e settingsUi yes "$CORE.test/$CORE.ArchiveGateRunner" | tee artifacts/evidence/settings-ui.txt
grep -q 'INSTRUMENTATION_RESULT: result=PASS' artifacts/evidence/settings-ui.txt
grep -q 'actual settings UI; no numeric defaults; invalid input; CAS conflict; nulls; no-op; reload' artifacts/evidence/settings-ui.txt
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db'"
