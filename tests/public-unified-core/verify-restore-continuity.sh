#!/usr/bin/env bash
set -euo pipefail
serial="$(adb -e get-serialno)"
[[ -n "$serial" ]]
export ANDROID_SERIAL="$serial"
[[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == 36 ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
app=org.glukopapa.v4.lite.core.ledgerprobe
apk="$RUNNER_TEMP/gp-ledger/ledger-probe.apk"
"$ANDROID_SDK_ROOT/build-tools/34.0.0/apksigner" verify "$apk"
adb install "$apk"
adb shell am instrument -w "$app/org.glukopapa.v4.lite.working.CorrectionRestoreInstrument" | tr -d '\r' > "$RUNNER_TEMP/gp168-evidence.txt"
grep -E '^INSTRUMENTATION_RESULT: (result|reason|restore_request_continuity)=' "$RUNNER_TEMP/gp168-evidence.txt"
grep -Fx 'INSTRUMENTATION_RESULT: restore_request_continuity=PASS' "$RUNNER_TEMP/gp168-evidence.txt"
grep -Fx 'INSTRUMENTATION_RESULT: result=PASS' "$RUNNER_TEMP/gp168-evidence.txt"
grep -Fx 'INSTRUMENTATION_CODE: -1' "$RUNNER_TEMP/gp168-evidence.txt"
printf 'GP168 ANDROID16 RESTORE REQUEST CONTINUITY PASS %s\n' "$(sha256sum "$apk" | cut -d' ' -f1)"
