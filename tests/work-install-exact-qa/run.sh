#!/usr/bin/env bash
# Target the real trial CORE with a separate disposable, same-CORE-signer testOnly APK.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?build or test}" "${2:?output directory}"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"; : "${sdk:?Android SDK required}"
mode="$1"; out="$2"; tools="$sdk/build-tools/34.0.0"
core=org.glukopapa.v4.lite.core
m01=org.glukopapa.v4.lite.m01
test_pkg=org.glukopapa.v4.lite.qa.installreceipt
runner=$test_pkg.ReceiptRestartInstrument
cert(){ "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
if [[ "$mode" == test ]]; then
    [[ "$(adb shell getprop ro.kernel.qemu)" == 1 && "$(adb shell getprop ro.build.version.sdk)" == 36 ]]
    for pkg in "$core" "$m01" "$test_pkg"; do [[ -z "$(adb shell pm list packages "$pkg")" ]]; done
    trap 'adb shell appops set "$core" REQUEST_INSTALL_PACKAGES default >/dev/null 2>&1 || true; for p in "$test_pkg" "$m01" "$core"; do adb uninstall "$p" >/dev/null 2>&1 || true; done' EXIT
    adb install "$out/core.apk"
    adb install -t "$out/restart-test.apk"
    expected="$(sha256sum "$out/m01.apk" | cut -d ' ' -f1)"
    size="$(stat -c '%s' "$out/m01.apk")"
    [[ "$expected" =~ ^[0-9a-f]{64}$ && "$size" =~ ^[0-9]+$ ]]
    wrong=0; [[ "${expected:0:1}" == 0 ]] && wrong=1
    : > "$out/restart-evidence.txt"
    for scenario in exact wrong; do
        adb shell appops set "$core" REQUEST_INSTALL_PACKAGES allow
        sha="$expected"
        if [[ "$scenario" == wrong ]]; then sha="$wrong${expected:1}"; fi
        arm="$(adb shell am instrument -w -e stage arm -e size "$size" -e sha "$sha" "$test_pkg/$runner")"
        printf '%s\n' "$arm" | tee -a "$out/restart-evidence.txt"
        grep -Fxq 'INSTRUMENTATION_RESULT: result=PASS' <<<"$arm"
        grep -Fxq 'INSTRUMENTATION_CODE: -1' <<<"$arm"
        pid="$(sed -n 's/^INSTRUMENTATION_RESULT: pid=\([0-9][0-9]*\)$/\1/p' <<<"$arm")"
        [[ "$pid" =~ ^[1-9][0-9]*$ ]]
        adb shell am force-stop "$core"
        for attempt in {1..20}; do
            [[ -z "$(adb shell pidof "$core" || true)" ]] && break
            sleep 0.2
        done
        [[ -z "$(adb shell pidof "$core" || true)" ]]
        # The platform isn't asked to install via our abandoned session. Use the exact signed
        # package as the synthetic persisted installed state between two real CORE processes.
        adb install "$out/m01.apk"
        recover="$(adb shell am instrument -w -e stage recover -e mode "$scenario" -e previousPid "$pid" "$test_pkg/$runner")"
        printf '%s\n' "$recover" | tee -a "$out/restart-evidence.txt"
        grep -Fxq 'INSTRUMENTATION_RESULT: result=PASS' <<<"$recover"
        grep -Fxq 'INSTRUMENTATION_CODE: -1' <<<"$recover"
        grep -Fxq "INSTRUMENTATION_RESULT: detail=$scenario settled in new CORE process after persisted active block" <<<"$recover"
        if [[ "$scenario" == exact ]]; then
            adb uninstall "$m01"
            [[ "$(adb shell pm clear "$core")" == Success ]]
        fi
    done
    exit 0
fi
[[ "$mode" == build ]]
: "${JAVA_HOME:?JDK required}"
api="$sdk/platforms/android-35/android.jar"
mkdir -p "$out"; out="$(realpath "$out")"
[[ ! -e "$out/restart-test.apk" ]]
t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
mkdir "$t/classes" "$t/dex"
export WORK_CORE_PASS=temporary-restart-core WORK_M01_PASS=temporary-restart-m01
export WORK_CORE_KEYSTORE="$t/core.p12" WORK_M01_KEYSTORE="$t/m01.p12"
export WORK_CORE_ALIAS=receiptprobe WORK_M01_ALIAS=receiptprobe WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=1
for role in CORE M01; do
    key=WORK_${role}_KEYSTORE; pass=WORK_${role}_PASS
    "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore "${!key}" \
        -storepass:env "$pass" -alias receiptprobe -dname "CN=Disposable $role receipt restart" -validity 1 >/dev/null
done
env -u WORK_RESTORE_UI_PROBE -u WORK_UPDATE_UI_PROBE -u WORK_LEDGER_V2_TRIAL \
    -u WORK_ENTRY_BOUND_TRIAL -u WORK_V1_BOUND_PROBE WORK_INSTALL_UI_PROBE=true \
    bash tools/build-work-pair.sh "$out"
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$t/classes" \
    tests/work-install-exact-qa/ReceiptRestartInstrument.java
"$JAVA_HOME/bin/jar" cf "$t/test.jar" -C "$t/classes" .
"$tools/d8" --release --min-api 34 --lib "$api" --output "$t/dex" "$t/test.jar"
cat > "$t/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$test_pkg" android:versionCode="1">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="35"/>
  <application android:testOnly="true" android:allowBackup="false"/>
  <instrumentation android:name="$runner" android:targetPackage="$core"/>
</manifest>
MANIFEST
"$tools/aapt2" link -o "$t/unsigned.apk" -I "$api" --manifest "$t/AndroidManifest.xml"
(cd "$t/dex"; zip -q "$t/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$t/unsigned.apk" "$t/aligned.apk"
"$tools/apksigner" sign --ks "$WORK_CORE_KEYSTORE" --ks-pass env:WORK_CORE_PASS --out "$out/restart-test.apk" "$t/aligned.apk"
[[ "$(cert "$out/core.apk")" == "$(cert "$out/restart-test.apk")" ]]
[[ "$(cert "$out/core.apk")" != "$(cert "$out/m01.apk")" ]]
"$tools/aapt2" dump xmltree --file AndroidManifest.xml "$out/restart-test.apk" > "$t/check"
grep -Eq 'testOnly\([^)]*\)=true' "$t/check"
if grep -Eq 'uses-permission|E: (activity|provider|service)' "$t/check"; then exit 1; fi
echo 'PASS trial CORE, M01 and separate testOnly same-CORE-signer restart instrumentation compiled'
