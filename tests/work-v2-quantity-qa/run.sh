#!/usr/bin/env bash
# Disposable V2 contract proof. No production APK or persistent signing key.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?build or test}" "${2:?artifact directory}"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${sdk:?Android SDK required}" "${JAVA_HOME:?JDK required}"
mode="$1"; out="$2"
pkg=org.glukopapa.v4.lite.qa.v2quantity
runner=org.glukopapa.v4.lite.working.QuantityOnlyInstrument
if [[ "$mode" == test ]]; then
  [[ "$(adb shell getprop ro.kernel.qemu)" == 1 && "$(adb shell getprop ro.build.version.sdk)" == 36 ]]
  [[ -z "$(adb shell pm list packages "$pkg")" ]]
  adb install -t "$out/quantity-test.apk"
  trap 'adb uninstall "$pkg" >/dev/null || true' EXIT
  adb shell am instrument -w "$pkg/$runner" | tee "$out/quantity-evidence.txt"
  grep -Fx 'INSTRUMENTATION_RESULT: result=PASS' "$out/quantity-evidence.txt"
  grep -Fx 'INSTRUMENTATION_CODE: -1' "$out/quantity-evidence.txt"
  exit
fi
[[ "$mode" == build ]]
tools="$sdk/build-tools/34.0.0"
api="$sdk/platforms/android-35/android.jar"
mkdir -p "$out"; out="$(realpath "$out")"
[[ ! -e "$out/quantity-test.apk" ]]
t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT
mkdir "$t/classes" "$t/dex"
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$t/classes" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/{FactCodec,FactIntent}.java \
  core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java \
  core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/CgmIntake.java \
  core/chart/src/main/java/org/glukopapa/v4/lite/chart/CgmChart.java \
  core/working/history/org/glukopapa/v4/lite/working/*.java \
  core/correction/src/main/java/org/glukopapa/v4/lite/correction/CorrectionCodec.java \
  core/working/correction/org/glukopapa/v4/lite/working/*.java \
  core/working/java/org/glukopapa/v4/lite/working/*.java \
  tests/work-v2-quantity-qa/QuantityOnlyInstrument.java
"$JAVA_HOME/bin/jar" cf "$t/test.jar" -C "$t/classes" .
"$tools/d8" --release --min-api 34 --lib "$api" --output "$t/dex" "$t/test.jar"
cat > "$t/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$pkg" android:versionCode="1">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="35"/>
  <application android:testOnly="true" android:allowBackup="false"/>
  <instrumentation android:name="$runner" android:targetPackage="$pkg"/>
</manifest>
MANIFEST
"$tools/aapt2" link -o "$t/unsigned.apk" -I "$api" -A core/working/assets -A core/working/correction/assets --manifest "$t/AndroidManifest.xml"
(cd "$t/dex"; zip -q "$t/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$t/unsigned.apk" "$t/aligned.apk"
export QA_QUANTITY_PASS=temporary-v2-quantity-test
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$t/key.p12" \
  -storetype PKCS12 -storepass:env QA_QUANTITY_PASS -alias probe -dname 'CN=Disposable V2 quantity-only' -validity 1 >/dev/null
"$tools/apksigner" sign --ks "$t/key.p12" --ks-pass env:QA_QUANTITY_PASS --out "$out/quantity-test.apk" "$t/aligned.apk"
"$tools/apksigner" verify "$out/quantity-test.apk"
"$tools/aapt2" dump xmltree --file AndroidManifest.xml "$out/quantity-test.apk" > "$t/manifest-check"
grep -Eq 'testOnly\([^)]*\)=true' "$t/manifest-check"
if grep -Eq 'android.permission.INTERNET|E: (provider|activity|service)' "$t/manifest-check"; then exit 1; fi
echo 'PASS isolated compiled V2 quantity QA APK is testOnly and has no app endpoints'
