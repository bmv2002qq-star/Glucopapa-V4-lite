#!/usr/bin/env bash
set -euo pipefail
out="$(realpath -e "$1")"
src=tests/public-unified-core
api="$ANDROID_SDK_ROOT/platforms/android-36/android.jar"
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
javac --release 17 -cp "$api" -d "$tmp/classes" "$src/LinkedCheckpointInstrument.java"
jar cf "$tmp/probe.jar" -C "$tmp/classes" .
"$bt/d8" --release --min-api 36 --lib "$api" --output "$tmp/dex" "$tmp/probe.jar"
"$bt/aapt2" link -I "$api" --manifest "$src/LinkedCheckpointManifest.xml" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$bt/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
"$bt/apksigner" sign --ks "$WORK_CORE_KEYSTORE" --ks-key-alias "$WORK_CORE_ALIAS" \
  --ks-pass env:WORK_CORE_PASS --out "$out/checkpoint.apk" "$tmp/aligned.apk"
pin(){ "$bt/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
expected="$(pin "$out/core.apk")"
[[ -n "$expected" && "$(pin "$out/checkpoint.apk")" == "$expected" ]]
