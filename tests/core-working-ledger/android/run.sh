#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../.."
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${sdk:?Set ANDROID_SDK_ROOT}" "${JAVA_HOME:?Set JAVA_HOME}"
tools="$sdk/build-tools/34.0.0"
api="$sdk/platforms/android-35/android.jar"
mode="${1:-build}"
out="${2:-artifacts}"
runner="${3:-LedgerInstrument}"
case "$runner" in LedgerInstrument|TypedWriterInstrument|JournalReadInstrument|JournalNutritionCapInstrument|JournalPortInstrument|FactIntakeInstrument|FactReviewInstrument|FactInboxInstrument|CatalogStoreInstrument|LedgerBackupInstrument|LedgerReceiptProjectionInstrument|LedgerRestoreInstrument|ProtectedOriginalInstrument|ArchiveCompareInstrument|LedgerRollbackInstrument|LedgerLateReceiptRollbackInstrument|NativeRestoreReceiptInstrument|CgmStoreInstrument|CgmBatchInstrument|CgmProjectionInstrument|CgmHistoryViewInstrument|CorrectionPreviewInstrument|CorrectionMigrationInstrument|CorrectionAppendInstrument|CorrectionArchiveInstrument|CorrectionRestoreInstrument|CorrectionRestoreRollbackInstrument|CorrectionLegacyArchiveInstrument|CorrectionProjectionInstrument|CorrectionNativeInstrument|CorrectionFilesInstrument) ;; *) exit 2 ;; esac
mkdir -p "$out"; out="$(cd "$out" && pwd)"
testdir=tests/core-working-ledger/android
if [[ "$mode" == build ]]; then
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  mkdir -p "$tmp/classes" "$tmp/dex" "$tmp/assets"
  manifest="$testdir/AndroidManifest.xml"
  qa_args=()
  if [[ "$runner" == CgmProjectionInstrument ]]; then
    manifest="$testdir/TimelineTestManifest.xml"
  elif [[ "$runner" == NativeRestoreReceiptInstrument ]]; then
    receipt_qa=tests/work-native-receipt-qa
    python3 "$receipt_qa/generate.py" "$tmp/receipt"
    qa_args=("$tmp/receipt/"*.java "$receipt_qa/NativeRestoreReceiptInstrument.java" "$receipt_qa/NativeRestoreLossInstrument.java")
    sed '/<\/manifest>/i\    <instrumentation android:name="org.glukopapa.v4.lite.working.NativeRestoreReceiptInstrument" android:targetPackage="org.glukopapa.v4.lite.core.ledgerprobe" />' "$manifest" > "$tmp/receipt-manifest.xml"
    sed -i '/<\/manifest>/i\    <instrumentation android:name="org.glukopapa.v4.lite.working.NativeRestoreLossInstrument" android:targetPackage="org.glukopapa.v4.lite.core.ledgerprobe" />' "$tmp/receipt-manifest.xml"
    manifest="$tmp/receipt-manifest.xml"
  fi
  cp core/working/assets/* core/working/correction/assets/* "$tmp/assets/"
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" \
    contracts/src/main/java/org/glukopapa/v4/lite/contract/{FactCodec,FactIntent}.java \
    core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java \
    core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/CgmIntake.java \
    core/chart/src/main/java/org/glukopapa/v4/lite/chart/CgmChart.java \
    core/working/history/org/glukopapa/v4/lite/working/*.java \
    modules/m02/catalog/src/main/java/org/glukopapa/v4/lite/plate/ManualCatalog.java \
    modules/m02/domain/src/main/java/org/glukopapa/v4/lite/plate/PortionLedger.java \
    modules/m02/working/catalog/org/glukopapa/v4/lite/plate/PrivateManualCatalog.java \
    core/correction/src/main/java/org/glukopapa/v4/lite/correction/CorrectionCodec.java \
    core/working/correction/org/glukopapa/v4/lite/working/*.java \
    core/working/app/org/glukopapa/v4/lite/working/WorkingOwnerState.java \
    core/working/java/org/glukopapa/v4/lite/working/*.java "$testdir"/*Instrument.java "$testdir"/*Activity.java "$testdir"/TestTimelineUi.java "${qa_args[@]}"
  "$JAVA_HOME/bin/jar" cf "$tmp/test.jar" -C "$tmp/classes" .
  "$tools/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/test.jar"
  "$tools/aapt2" link -o "$tmp/unsigned.apk" -I "$api" -A "$tmp/assets" --manifest "$manifest"
  (cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
  "$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
  export LEDGER_PROBE_PASS=temporary-ledger-probe-only
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/probe.p12" \
    -storetype PKCS12 -storepass:env LEDGER_PROBE_PASS -alias ledgerprobe -dname 'CN=V4 SQLite Test' -validity 1 >/dev/null
  "$tools/apksigner" sign --ks "$tmp/probe.p12" --ks-pass env:LEDGER_PROBE_PASS --out "$out/ledger-probe.apk" "$tmp/aligned.apk"
  "$tools/apksigner" verify "$out/ledger-probe.apk"
elif [[ "$mode" == test ]]; then
  install_flags=()
  if [[ "$runner" == CgmProjectionInstrument ]]; then install_flags=(-t); fi
  adb install "${install_flags[@]}" "$out/ledger-probe.apk"
  adb shell am instrument -w org.glukopapa.v4.lite.core.ledgerprobe/org.glukopapa.v4.lite.working."$runner" \
    | tee "$out/android-ledger-evidence.txt"
  grep -q 'INSTRUMENTATION_RESULT: result=PASS' "$out/android-ledger-evidence.txt"
else
  exit 2
fi
