#!/usr/bin/env bash
# Called only within build-entry-probe's disposable CORE certificate scope.
set -euo pipefail
: "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}" "${PROBE_CORE_KEY:?}" "${WORK_ENTRY_PASS:?}" "${WORK_ENTRY_ALIAS:?}" "${1:?output}"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
out="$(realpath "$1")"
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT

if [[ "${2:-}" == meal-picker ]]; then
  mkdir -p "$tmp/classes" "$tmp/dex"
  testdir=tests/work-apk/meal-picker-fixture
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" \
    contracts/src/main/java/org/glukopapa/v4/lite/contract/{FactCodec,FactIntent}.java \
    core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java \
    core/working/java/org/glukopapa/v4/lite/working/*.java \
    core/working/app/org/glukopapa/v4/lite/working/WorkingOwnerState.java "$testdir/FixtureMealPicker.java"
  "$JAVA_HOME/bin/jar" cf "$tmp/only-probe.jar" -C "$tmp/classes" org/glukopapa/v4/lite/working/FixtureMealPicker.class
  "$tools/d8" --release --min-api 36 --lib "$api" --classpath "$tmp/classes" --output "$tmp/dex" "$tmp/only-probe.jar"
  "$tools/aapt2" link -I "$api" --manifest "$testdir/AndroidManifest.xml" -o "$tmp/unsigned.apk"
  (cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
  "$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
  "$tools/apksigner" sign --ks "$PROBE_CORE_KEY" --ks-key-alias "$WORK_ENTRY_ALIAS" \
    --ks-pass env:WORK_ENTRY_PASS --out "$out/fixture-meal-picker.apk" "$tmp/aligned.apk"
  pins() { "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
  expected="$(pins "$out/core.apk")"
  [[ -n "$expected" && "$(pins "$out/fixture-meal-picker.apk")" == "$expected" ]]
  exit 0
fi
mkdir -p "$tmp/classes" "$tmp/dex" "$out/transfer-host"
testdir=tests/work-apk/transfer
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/{FactCodec,FactIntent}.java \
  core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java \
  core/working/java/org/glukopapa/v4/lite/working/*.java "$testdir/FixtureLinkedWriter.java" "$testdir/FixtureStageRecovery.java"
"$JAVA_HOME/bin/jar" cf "$tmp/only-probe.jar" -C "$tmp/classes" org/glukopapa/v4/lite/working/FixtureLinkedWriter.class \
  -C "$tmp/classes" org/glukopapa/v4/lite/working/FixtureStageRecovery.class
"$tools/d8" --release --min-api 34 --lib "$api" --classpath "$tmp/classes" --output "$tmp/dex" "$tmp/only-probe.jar"
"$tools/aapt2" link -I "$api" --manifest "$testdir/AndroidManifest.xml" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$PROBE_CORE_KEY" --ks-key-alias "$WORK_ENTRY_ALIAS" \
    --ks-pass env:WORK_ENTRY_PASS --out "$out/fixture-transfer.apk" "$tmp/aligned.apk"
pins() { "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
[[ "$(pins "$out/fixture-transfer.apk")" == "$(pins "$out/core.apk")" ]]
"$JAVA_HOME/bin/javac" -d "$out/transfer-host" core/working/java/org/glukopapa/v4/lite/working/WorkingBackupEnvelope.java \
  "$testdir/FixtureArchivePipe.java"
