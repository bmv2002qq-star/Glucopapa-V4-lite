#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
test "$#" = 2
mode="$1"; out="$2"
pkg=org.glukopapa.v4.lite.qa.installedbytes
core=org.glukopapa.v4.lite.core
m01=org.glukopapa.v4.lite.m01
runner=org.glukopapa.v4.lite.qa.InstalledBytesInstrument
if [[ "$mode" == test ]]; then
  [[ "$(adb shell getprop ro.kernel.qemu)" == 1 && "$(adb shell getprop ro.build.version.sdk)" == 36 ]]
  for app in "$core" "$m01" "$pkg"; do [[ -z "$(adb shell pm list packages "$app")" ]]; done
  cert="$(cat "$out/m01-cert.txt")"
  sha="$(sha256sum "$out/m01.apk" | cut -d ' ' -f 1)"
  bytes="$(stat -c %s "$out/m01.apk")"
  trap 'for app in "$pkg" "$m01" "$core"; do adb uninstall "$app" >/dev/null 2>&1 || true; done' EXIT
  adb install "$out/core.apk"
  adb install "$out/m01.apk"
  adb install -t "$out/installed-bytes-probe.apk"
  adb shell am instrument -w -e m01Cert "$cert" -e m01Sha "$sha" -e m01Bytes "$bytes" "$pkg/$runner" | tee "$out/source-dir-evidence.txt"
  grep -Fx 'INSTRUMENTATION_RESULT: result=PASS' "$out/source-dir-evidence.txt"
  grep -Fx 'INSTRUMENTATION_CODE: -1' "$out/source-dir-evidence.txt"
  exit
fi
[[ "$mode" == build ]]
test -x "$JAVA_HOME/bin/javac"
mkdir -p "$out"; out="$(realpath "$out")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
export WORK_ENTRY_ALIAS=validation WORK_ENTRY_PASS=temporary-build-validation
for role in core m01 m02 m03; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/$role.p12" -storetype PKCS12 \
    -storepass:env WORK_ENTRY_PASS -alias "$WORK_ENTRY_ALIAS" -dname "CN=Temporary validation $role" -validity 2 >/dev/null
done
pin() { "$JAVA_HOME/bin/keytool" -exportcert -keystore "$tmp/$1.p12" -storepass:env WORK_ENTRY_PASS \
  -alias "$WORK_ENTRY_ALIAS" | sha256sum | cut -d ' ' -f 1; }
export WORK_CORE_SIGNER_SHA256="$(pin core)" WORK_M02_SIGNER_SHA256="$(pin m02)" WORK_M03_SIGNER_SHA256="$(pin m03)"
WORK_CORE_KEYSTORE="$tmp/core.p12" WORK_M01_KEYSTORE="$tmp/m01.p12" WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" \
  WORK_M01_ALIAS="$WORK_ENTRY_ALIAS" WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_M01_PASS="$WORK_ENTRY_PASS" \
  WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=1 bash tools/build-work-pair.sh "$out"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
mkdir "$tmp/classes" "$tmp/dex"
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" tests/work-source-dir-qa/InstalledBytesInstrument.java
"$JAVA_HOME/bin/jar" cf "$tmp/probe.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/probe.jar"
cat > "$tmp/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$pkg">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="35"/>
  <application android:testOnly="true" android:allowBackup="false"/>
  <instrumentation android:name="$runner" android:targetPackage="$core" android:functionalTest="true"/>
</manifest>
MANIFEST
"$tools/aapt2" link -I "$api" --manifest "$tmp/AndroidManifest.xml" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$tmp/core.p12" --ks-key-alias "$WORK_ENTRY_ALIAS" \
  --ks-pass env:WORK_ENTRY_PASS --out "$out/installed-bytes-probe.apk" "$tmp/aligned.apk"
signer() { "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
[[ "$(signer "$out/installed-bytes-probe.apk")" == "$(pin core)" ]]
[[ "$(signer "$out/core.apk")" == "$(pin core)" ]]
[[ "$(signer "$out/m01.apk")" == "$(pin m01)" && "$(pin core)" != "$(pin m01)" ]]
pin m01 > "$out/m01-cert.txt"
