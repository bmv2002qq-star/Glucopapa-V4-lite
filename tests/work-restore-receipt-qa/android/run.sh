#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../.."
a=tests/work-restore-receipt-qa/android
mkdir -p "$2"; out="$(realpath "$2")"
pkg=org.glukopapa.v4.lite.qa.receipt
if [[ "$1" == test ]]; then
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
  [[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == 36 ]]
  [[ -z "$(adb shell pm list packages "$pkg" | tr -d '\r')" ]]
  [[ -z "$(adb shell pm list packages com.eveningoutpost.dexdrip | tr -d '\r')" ]]
  adb install -t "$out/receipt-qa.apk"
  trap 'adb uninstall "$pkg" >/dev/null 2>&1 || true' EXIT
  runner="$pkg/$pkg.ReceiptInstrument"
  checked() {
    local log
    log="$(adb shell am instrument -w -e phase "$1" "$runner")"
    printf '%s\n' "$log"
    grep -q '^INSTRUMENTATION_RESULT: result=PASS' <<< "$log"
    grep -q '^INSTRUMENTATION_CODE: -1' <<< "$log"
  }
  crash() {
    local log
    adb logcat -c
    log="$(adb shell am instrument -w -e phase "$1" "$runner" 2>&1 || true)"
    if grep -q '^INSTRUMENTATION_RESULT: result=PASS' <<< "$log"; then
      echo "Unexpected final response in interruption phase" >&2; return 1
    fi
    [[ -z "$(adb shell pidof "$pkg" | tr -d '\r')" ]]
    adb logcat -d -s V4ReceiptFixture:I | grep -F "$2"
  }
  (
    checked seed
    crash before BEFORE_COMMIT
    checked verify-before
    crash after AFTER_COMMIT
    checked verify-after
  ) | tee "$out/restore-receipt-evidence.txt"
  exit 0
fi
[[ "$1" == build ]]
: "${ANDROID_SDK_ROOT:?}" "${JAVA_HOME:?}"
t="$ANDROID_SDK_ROOT/build-tools/34.0.0"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
"$JAVA_HOME/bin/javac" --release 17 -cp "$api" -d "$tmp/classes" "$a/ReceiptInstrument.java"
"$JAVA_HOME/bin/jar" cf "$tmp/probe.jar" -C "$tmp/classes" .
"$t/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/probe.jar"
"$t/aapt2" link -I "$api" --manifest "$a/AndroidManifest.xml" -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$t/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
export QA_LOCAL_PASS=disposable-receipt-test
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/test.p12" -storetype PKCS12   -storepass:env QA_LOCAL_PASS -alias probe -dname 'CN=Disposable receipt test' -validity 1 >/dev/null
"$t/apksigner" sign --ks "$tmp/test.p12" --ks-pass env:QA_LOCAL_PASS --out "$out/receipt-qa.apk" "$tmp/aligned.apk"
"$t/apksigner" verify --min-sdk-version 36 --max-sdk-version 36 "$out/receipt-qa.apk"
