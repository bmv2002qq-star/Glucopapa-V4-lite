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
  rc=0
  lost="$(timeout 120s adb shell am instrument -w -e phase apply-loss "$runner" 2>&1)" || rc=$?
  if [[ "$rc" == 124 || "$rc" == 137 ]]; then
    echo 'Instrumentation transport timed out' >&2; exit 1
  fi
  if ! grep -qx 'INSTRUMENTATION_RESULT: shortMsg=Process crashed\.' <<< "$lost" ||
     ! grep -qx 'INSTRUMENTATION_CODE: 0' <<< "$lost" ||
     [[ "$(grep -c '^INSTRUMENTATION_RESULT:' <<< "$lost")" != 1 ]]; then
    echo 'Expected only the OS process death report, not an application callback' >&2
    printf '%s\n' "$lost"; exit 1
  fi
  [[ -z "$(adb shell pidof "$pkg" | tr -d '\r')" ]]
  result="$(adb logcat -d -s V4NativeReceipt:I | grep -F AFTER_NATIVE_COMMIT_BEFORE_REPLY)"
  [[ "$(grep -c AFTER_NATIVE_COMMIT_BEFORE_REPLY <<< "$result")" == 1 ]]
  printf '%s\n' "$result"
  # Only after actual death has been proved: clear any stale instrumentation task.
  adb shell am force-stop "$pkg"
  if [[ -n "$(adb shell pidof "$pkg" | tr -d '\r')" ]]; then
    echo 'Fixture process must be absent before reconciliation' >&2; exit 1
  fi
  adb logcat -c
  stable="$(timeout 120s adb shell am instrument -w -e phase reconcile "$runner")"
  printf '%s\n' "$stable"
  if ! grep -q '^INSTRUMENTATION_RESULT: result=PASS' <<< "$stable" ||
     ! grep -q '^INSTRUMENTATION_CODE: -1' <<< "$stable"; then
    adb logcat -d -t 40 -b crash || true
    adb logcat -d -s V4NativeReceipt:I || true
    exit 1
  fi
) | tee "$out/native-receipt-loss-evidence.txt"
