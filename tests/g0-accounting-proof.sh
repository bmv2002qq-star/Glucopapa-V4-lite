#!/usr/bin/env bash
set -euo pipefail
p=org.glukopapa.v4.lite.g0
mkdir -p artifacts/evidence
for module in core m01 m02 m03; do
  adb install "artifacts/$module.apk"
  adb install "artifacts/$module-test.apk"
done
proof(){
  local label="$1" runner="$2"; shift 2
  local result="artifacts/evidence/$label.txt"
  adb shell am instrument -w "$@" "$runner" | tee "$result"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "$result"
}
field(){ sed -n "s/^INSTRUMENTATION_RESULT: $1=//p" "artifacts/evidence/$2.txt" | tr -d '\r'; }
admin(){ proof "admin-$1" "$p.core.test/$p.core.ArchiveGateRunner" -e typedIpc "$1"; }
m02="$p.m02.test/$p.m02.SmokeRunner"
m03="$p.m03.test/$p.m03.SmokeRunner"
m01="$p.m01.test/$p.m01.ProbeRunner"
admin seed
proof plate-editor "$m02" -e plateEdit yes
grep -q 'two editable portions; reorder; remove; unknown totals; preview invalidation; no record' artifacts/evidence/plate-editor.txt

proof catalog-seed "$m02" -e catalog seed
adb shell am force-stop "$p.m02"
proof catalog-verify "$m02" -e catalog verify
seed_pid=$(field pid catalog-seed)
verify_pid=$(field pid catalog-verify)
test -n "$seed_pid" && test -n "$verify_pid" && test "$seed_pid" != "$verify_pid"
proof catalog-cleanup "$m02" -e catalog cleanup
adb shell "run-as $p.m02 sh -c 'test ! -e databases/g0_catalog.db'"

proof record-plate "$m02" -e recordUi yes
meal=$(field detail record-plate)
[[ "$meal" == synthetic-* ]]
proof record-injection "$m03" -e recordUi yes -e link "$meal"
injection=$(field detail record-injection)
[[ "$injection" == synthetic-* && "$injection" != "$meal" ]]
adb shell am force-stop "$p.core"
adb shell am force-stop "$p.m01"
proof journal-readback "$m01" -e freshUiRecordJournal yes -e meal "$meal" -e injection "$injection"
grep -q 'two UI facts, one each, linked, revision 2' artifacts/evidence/journal-readback.txt
admin cleanup
