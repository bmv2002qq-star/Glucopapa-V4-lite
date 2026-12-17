#!/usr/bin/env bash
set -euo pipefail
out="$1"
probe=org.glukopapa.v4.lite.core.ledgerprobe
target="$probe/org.glukopapa.v4.lite.working.Q17ReviewRestartInstrument"
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
test "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 36
test -z "$(adb shell pm list packages org.glukopapa.v4.lite.core | tr -d '\r')"
adb install "$out/ledger-probe.apk"
adb shell am instrument -w -e phase seed "$target" | tr -d '\r' | tee "$out/seed.txt"
grep -Fxq 'INSTRUMENTATION_RESULT: result=PASS' "$out/seed.txt"
session=$(sed -n 's/^INSTRUMENTATION_RESULT: session=//p' "$out/seed.txt")
request=$(sed -n 's/^INSTRUMENTATION_RESULT: request=//p' "$out/seed.txt")
pid=$(sed -n 's/^INSTRUMENTATION_RESULT: pid=//p' "$out/seed.txt")
[[ "$session" =~ ^[0-9a-f-]{36}$ && "$request" =~ ^[0-9a-f-]{36}$ && "$pid" =~ ^[0-9]+$ ]]
for phase in reopen_cancel after_cancel; do
  adb shell am force-stop "$probe"
  live=$(adb shell "pidof $probe || test \$? -eq 1" | tr -d '\r')
  test -z "$live"
  adb shell am instrument -w -e phase "$phase" -e previous_pid "$pid" -e session "$session" -e request "$request" "$target" | tr -d '\r' | tee "$out/$phase.txt"
  grep -Fxq 'INSTRUMENTATION_RESULT: result=PASS' "$out/$phase.txt"
  pid=$(sed -n 's/^INSTRUMENTATION_RESULT: pid=//p' "$out/$phase.txt")
  [[ "$pid" =~ ^[0-9]+$ ]]
done
