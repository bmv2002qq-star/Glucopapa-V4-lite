#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${sdk:?Set ANDROID_SDK_ROOT}"
: "${JAVA_HOME:?Set JAVA_HOME to JDK 17}"
: "${XDRIP_CHECK_KEYSTORE:?Set an absolute path for the isolated diagnostic signing key}"
: "${XDRIP_CHECK_STOREPASS:?Set the diagnostic keystore password}"
tool="$sdk/build-tools/34.0.0"
platform="$sdk/platforms/android-35/android.jar"
out="${1:-artifacts}"
mkdir -p "$out"; out="$(cd "$out" && pwd)"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
mkdir -p "$temp/classes" "$temp/dex"
src=core/source
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$platform" -d "$temp/classes" \
  core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/CgmIntake.java \
  "$src"/src/main/java/org/glukopapa/v4/lite/source/*.java \
  "$src"/android/org/glukopapa/v4/lite/source/*.java \
  "$src"/diagnostic/java/org/glukopapa/v4/lite/source/*.java
"$JAVA_HOME/bin/jar" cf "$temp/classes.jar" -C "$temp/classes" .
"$tool/d8" --release --min-api 34 --lib "$platform" --output "$temp/dex" "$temp/classes.jar"
"$tool/aapt2" link -o "$temp/unsigned.apk" -I "$platform" --manifest "$src/diagnostic/AndroidManifest.xml"
(cd "$temp/dex" && zip -q "$temp/unsigned.apk" classes*.dex)
"$tool/zipalign" -f 4 "$temp/unsigned.apk" "$temp/aligned.apk"
"$tool/apksigner" sign --ks "$XDRIP_CHECK_KEYSTORE" --ks-key-alias sourcecheck \
  --ks-pass env:XDRIP_CHECK_STOREPASS --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --v4-signing-enabled false --out "$temp/sourcecheck.apk" "$temp/aligned.apk"
"$tool/apksigner" verify --verbose --print-certs "$temp/sourcecheck.apk" > "$out/APK-SIGNER.txt"
grep -Eq '^Verified using v3 scheme .*: true$' "$out/APK-SIGNER.txt"
"$tool/aapt" dump badging "$temp/sourcecheck.apk" > "$temp/apk-badging"
grep -q "^package: name='org.glukopapa.v4.lite.core.sourcecheck' " "$temp/apk-badging"
grep -q "^sdkVersion:'34'$" "$temp/apk-badging"
"$tool/aapt" dump permissions "$temp/sourcecheck.apk" > "$temp/permissions"
! grep -qE '^uses-permission|^permission:' "$temp/permissions"
cat "$temp/apk-badging" "$temp/permissions" > "$out/APK-INFO.txt"
mv "$temp/sourcecheck.apk" "$out/Glucopapa-V4-Lite-xDrip-Check.apk"
(cd "$out" && sha256sum Glucopapa-V4-Lite-xDrip-Check.apk > SHA256SUMS.txt)
