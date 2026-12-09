#!/usr/bin/env bash
set -euo pipefail
mkdir -p artifacts/evidence
BASE=org.glukopapa.v4.lite.g0
CORE="$BASE.core"
admin="$CORE.test/$CORE.ArchiveGateRunner"
for name in core m04 m05; do
  ! adb shell pm list packages "$BASE.$name" | grep -q '^package:'
  adb install "artifacts/$name.apk"
  adb install "artifacts/$name-test.apk"
done
guard(){
  adb shell am instrument -w -e typedIpc "$1" "$admin" | tee "artifacts/evidence/admin-$1.txt"
  grep -q '^INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/admin-$1.txt"
}
client(){
  local mod="$1" mode="$2" tag="$3" pkg="$BASE.$1"
  adb shell am instrument -w -e modelCut "$mode" "$pkg.test/$pkg.ResearchRunner" | tee "artifacts/evidence/$mod-$tag.txt"
  grep -q '^INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/$mod-$tag.txt"
}
numeric(){
  local mod="$1" phase="$2" pkg="$BASE.$1"
  adb shell am instrument -w -e goldenNumeric "$phase" "$pkg.test/$pkg.ResearchRunner" | tee "artifacts/evidence/$mod-numeric-$phase.txt"
  grep -q '^INSTRUMENTATION_RESULT: result=PASS' "artifacts/evidence/$mod-numeric-$phase.txt"
}
numericCut(){ sed -n 's/^INSTRUMENTATION_RESULT: numericCut=//p' "$1" | tr -d '\r'; }
cut(){ sed -n 's/^INSTRUMENTATION_RESULT: cut=//p' "$1" | tr -d '\r'; }
uid(){ sed -n 's/^INSTRUMENTATION_RESULT: clientUid=//p' "$1" | tr -d '\r'; }
guard seedModelInput
guard enableModelInput
client m04 rows-off rows-off;client m05 rows-off rows-off
guard enableModelRows
client m04 rows-before rows-before;client m05 rows-before rows-before
client m04 before before;client m05 before before
old="$(cut artifacts/evidence/m04-before.txt)"
test -n "$old" && test "$old" = "$(cut artifacts/evidence/m05-before.txt)"
cobuid="$(uid artifacts/evidence/m04-before.txt)"
iobuid="$(uid artifacts/evidence/m05-before.txt)"
test -n "$cobuid" && test -n "$iobuid" && test "$cobuid" != "$iobuid"
numeric m04 before;numeric m05 before
numericBefore="$(numericCut artifacts/evidence/m04-numeric-before.txt)"
test -n "$numericBefore" && test "$numericBefore" = "$(numericCut artifacts/evidence/m05-numeric-before.txt)"
guard restoreModelInput
adb shell am force-stop "$CORE"
client m04 stale stale;client m05 stale stale
test "$(cut artifacts/evidence/m04-stale.txt)" = STALE_DENIED
test "$(cut artifacts/evidence/m05-stale.txt)" = STALE_DENIED
client m04 after after;client m05 after after
client m04 rows-stale rows-stale;client m05 rows-stale rows-stale
client m04 rows-mismatch rows-mismatch;client m05 rows-mismatch rows-mismatch
client m04 rows-after rows-after;client m05 rows-after rows-after
next="$(cut artifacts/evidence/m04-after.txt)"
test -n "$next" && test "$next" = "$(cut artifacts/evidence/m05-after.txt)" && test "$old" != "$next"
numeric m04 after;numeric m05 after
numericAfter="$(numericCut artifacts/evidence/m04-numeric-after.txt)"
test -n "$numericAfter" && test "$numericAfter" = "$(numericCut artifacts/evidence/m05-numeric-after.txt)" && test "$numericBefore" != "$numericAfter"
guard cleanup
adb shell "run-as $CORE sh -c 'test ! -e databases/g0_typed_fixture.db'"
printf 'PASS role-scoped synthetic TEST rows before and after restore; default-off, mismatched revision and old epoch denied; provider coverage stays UNPROVEN\n'
printf 'PASS both Android test APKs compute only the independently pinned golden seed; same cut before/after, no estimate from unproven rows, no dose output\n'
