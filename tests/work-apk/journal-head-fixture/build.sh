#!/usr/bin/env bash
# Separate disposable test APK. Never add it to a kit archive.
set -euo pipefail
: "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}" "${PROBE_M01_KEY:?}" "${WORK_ENTRY_PASS:?}" "${WORK_ENTRY_ALIAS:?}" "${1:?output}"
out="$(realpath "$1")"
src=tests/work-apk/journal-head-fixture
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" "$src/JournalHeadProbe.java"
"$JAVA_HOME/bin/jar" cf "$tmp/probe.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 36 --lib "$api" --output "$tmp/dex" "$tmp/probe.jar"
"$tools/aapt2" link -I "$api" --manifest "$src/AndroidManifest.xml" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$PROBE_M01_KEY" --ks-key-alias "$WORK_ENTRY_ALIAS" \
    --ks-pass env:WORK_ENTRY_PASS --out "$out/fixture-journal-head.apk" "$tmp/aligned.apk"
pin(){ "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
expected="$(pin "$out/m01.apk")"
[[ -n "$expected" && "$(pin "$out/fixture-journal-head.apk")" == "$expected" ]]
