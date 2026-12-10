#!/usr/bin/env bash
# This disposable test APK is separate from all four package roles and never shipped in WORK.
set -euo pipefail
: "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}" "${PROBE_M03_KEY:?}" "${WORK_ENTRY_PASS:?}" "${WORK_ENTRY_ALIAS:?}" "${1:?output}"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
out="$(realpath "$1")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
testdir=tests/work-apk/input-driver
sources=("$testdir/ExactFieldInput.java")
manifest="$testdir/AndroidManifest.xml"
apk=fixture-input-driver.apk
if [[ "${PROBE_BOUND_CAPABILITIES:-false}" == m02 ]]; then
  sources=("$testdir/CapabilityPeerProbe.java")
  manifest="$testdir/MealCapabilityManifest.xml"
  apk=fixture-capability-m02.apk
elif [[ "${PROBE_BOUND_CAPABILITIES:-false}" == true ]]; then
  sources+=("$testdir/CapabilityPeerProbe.java")
  sed '/<\/manifest>/i\    <queries><package android:name="org.glukopapa.v4.lite.core"/></queries>\n    <instrumentation android:name=".CapabilityPeerProbe" android:targetPackage="org.glukopapa.v4.lite.m03"/>\n    <instrumentation android:name=".CapabilityPeerProbe$WrongPeer" android:targetPackage="org.glukopapa.v4.lite.test.inputdriver"/>' "$manifest" > "$tmp/cap-manifest.xml"
  manifest="$tmp/cap-manifest.xml"
fi
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" "${sources[@]}"
"$JAVA_HOME/bin/jar" cf "$tmp/driver.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/driver.jar"
"$tools/aapt2" link -I "$api" --manifest "$manifest" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$PROBE_M03_KEY" --ks-key-alias "$WORK_ENTRY_ALIAS" --ks-pass env:WORK_ENTRY_PASS \
  --out "$out/$apk" "$tmp/aligned.apk"
"$tools/apksigner" verify "$out/$apk"
