#!/usr/bin/env bash
set -euo pipefail
out="${1:?APK directory}"
pkg=org.glukopapa.v4.lite.core.ledgerprobe
runner="$pkg/org.glukopapa.v4.lite.working.NativeRestoreLossInstrument"
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
[[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == 36 ]]
for forbidden in "$pkg" org.glukopapa.v4.lite.core com.eveningoutpost.dexdrip; do
  [[ -z "$(adb shell pm list packages "$forbidden" | tr -d '\r')" ]]
done
adb install "$out/ledger-probe.apk"
trap 'adb uninstall "$pkg" >/dev/null 2>&1 || true' EXIT
(
  adb logcat -c
  lost="$(timeout 120s adb shell am instrument -w -e phase apply-loss "$runner" 2>&1 || true)"
  if grep -Eq '^INSTRUMENTATION_(RESULT: result=PASS|CODE: -1)' <<< "$lost"; then
    echo 'Unexpected successful response in lost phase' >&2; exit 1
  fi
  [[ -z "$(adb shell pidof "$pkg" | tr -d '\r')" ]]
  result="$(adb logcat -d -s V4NativeReceipt:I | grep -F AFTER_NATIVE_COMMIT_BEFORE_REPLY)"
  [[ "$(grep -c AFTER_NATIVE_COMMIT_BEFORE_REPLY <<< "$result")" == 1 ]]
  printf '%s\n' "$result"
  stable="$(timeout 120s adb shell am instrument -w -e phase reconcile "$runner")"
  printf '%s\n' "$stable"
  grep -q '^INSTRUMENTATION_RESULT: result=PASS' <<< "$stable"
  grep -q '^INSTRUMENTATION_CODE: -1' <<< "$stable"
) | tee "$out/native-receipt-loss-evidence.txt"
