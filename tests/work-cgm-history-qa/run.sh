#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
a=tests/work-cgm-history-qa
mkdir -p "$2"; out="$(realpath "$2")"
pkg=org.glukopapa.v4.lite.qa.history
if [[ "$1" == test ]]; then
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
  [[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == 36 ]]
  [[ -z "$(adb shell pm list packages "$pkg" | tr -d '\r')" ]]
  [[ -z "$(adb shell pm list packages com.eveningoutpost.dexdrip | tr -d '\r')" ]]
  adb install -t "$out/history-qa.apk"
  trap 'adb uninstall "$pkg" >/dev/null 2>&1 || true' EXIT
  adb shell am instrument -w "$pkg/org.glukopapa.v4.lite.working.HistoryInstrument" | tee "$out/history-evidence.txt"
  grep -q '^INSTRUMENTATION_RESULT: result=PASS' "$out/history-evidence.txt"
  grep -q '^INSTRUMENTATION_CODE: -1' "$out/history-evidence.txt"
  exit 0
fi
[[ "$1" == build ]]
: "${ANDROID_SDK_ROOT:?}" "${JAVA_HOME:?}"
t="$ANDROID_SDK_ROOT/build-tools/34.0.0"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
"$JAVA_HOME/bin/javac" --release 17 -cp "$api" -d "$tmp/classes" "$a/HistoryInstrument.java" \
  core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/{CgmIntake,XdripSgvAdapter}.java \
  core/source/src/main/java/org/glukopapa/v4/lite/source/XdripDisplayContract.java \
  core/working/java/org/glukopapa/v4/lite/working/WorkingCgmStore.java
"$JAVA_HOME/bin/jar" cf "$tmp/probe.jar" -C "$tmp/classes" .
"$t/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/probe.jar"
"$t/aapt2" link -I "$api" --manifest "$a/AndroidManifest.xml" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$t/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
export QA_LOCAL_PASS=disposable-history-test
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/test.p12" -storetype PKCS12   -storepass:env QA_LOCAL_PASS -alias probe -dname 'CN=Disposable history test' -validity 1 >/dev/null
"$t/apksigner" sign --ks "$tmp/test.p12" --ks-pass env:QA_LOCAL_PASS --out "$out/history-qa.apk" "$tmp/aligned.apk"
"$t/apksigner" verify --min-sdk-version 36 --max-sdk-version 36 "$out/history-qa.apk"
