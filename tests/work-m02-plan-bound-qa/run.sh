#!/usr/bin/env bash
# Local SDK build of ordinary signed WORK packages and one isolated M02 instrumentation APK.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?build or test}" "${2:?output directory}"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"; : "${sdk:?Android SDK required}"
mode="$1"; out="$2"; tools="$sdk/build-tools/34.0.0"
m02=org.glukopapa.v4.lite.m02
probe=org.glukopapa.v4.lite.qa.planbound
runner="$probe.PlanBoundInstrument"
cert(){ "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
if [[ "$mode" == test ]]; then
    python3 tests/work-m02-plan-bound-qa/bound-probe.py "$out" | tee "$out/plan-bound-evidence.txt"
    exit
fi
[[ "$mode" == build ]]
: "${JAVA_HOME:?JDK required}"
api="$sdk/platforms/android-35/android.jar"
mkdir -p "$out"; out="$(realpath "$out")"
[[ ! -e "$out/plan-bound-test.apk" ]]
t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
mkdir "$t/classes" "$t/dex"
export WORK_CORE_PASS=temporary-planlink-core WORK_M01_PASS=temporary-planlink-m01 WORK_ENTRY_PASS=temporary-planlink-m02
export WORK_CORE_KEYSTORE="$t/core.p12" WORK_M01_KEYSTORE="$t/m01.p12" WORK_ENTRY_KEYSTORE="$t/m02.p12"
export WORK_CORE_ALIAS=planlinkprobe WORK_M01_ALIAS=planlinkprobe WORK_ENTRY_ALIAS=planlinkprobe
export WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=1 WORK_ENTRY_VERSION_CODE=1
for role in CORE M01 ENTRY; do
    key=WORK_${role}_KEYSTORE;pass=WORK_${role}_PASS
    "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore "${!key}" \
        -storepass:env "$pass" -alias planlinkprobe -dname "CN=Disposable $role plan-link QA" -validity 2 >/dev/null
done
export WORK_M02_SIGNER_SHA256="$("$JAVA_HOME/bin/keytool" -exportcert -keystore "$WORK_ENTRY_KEYSTORE" \
    -storepass:env WORK_ENTRY_PASS -alias planlinkprobe | sha256sum | cut -d ' ' -f1)"
m01_pin="$("$JAVA_HOME/bin/keytool" -exportcert -keystore "$WORK_M01_KEYSTORE"     -storepass:env WORK_M01_PASS -alias planlinkprobe | sha256sum | cut -d ' ' -f1)"
env -u WORK_INSTALL_UI_PROBE -u WORK_RESTORE_UI_PROBE -u WORK_UPDATE_UI_PROBE -u WORK_LEDGER_V2_TRIAL     -u WORK_ENTRY_BOUND_TRIAL WORK_V1_BOUND_PROBE=true WORK_PEER_SIGNER_SHA256="$m01_pin"     bash tools/build-work-pair.sh "$t/bound-core" core
export WORK_CORE_SIGNER_SHA256="$(cert "$t/bound-core/core.apk")"
env -u WORK_INSTALL_UI_PROBE -u WORK_RESTORE_UI_PROBE -u WORK_UPDATE_UI_PROBE -u WORK_LEDGER_V2_TRIAL     -u WORK_ENTRY_BOUND_TRIAL WORK_V1_BOUND_PROBE=false WORK_PEER_SIGNER_SHA256="$WORK_CORE_SIGNER_SHA256"     bash tools/build-work-pair.sh "$t/reader" m01
cp "$t/bound-core/core.apk" "$t/reader/m01.apk" "$out/"
WORK_ENTRY_BOUND_TRIAL=true bash tools/build-work-entry.sh m02 "$out"

"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$t/classes" tests/work-m02-plan-bound-qa/PlanBoundInstrument.java
"$JAVA_HOME/bin/jar" cf "$t/test.jar" -C "$t/classes" .
"$tools/d8" --release --min-api 34 --lib "$api" --output "$t/dex" "$t/test.jar"
cat > "$t/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$probe" android:versionCode="1">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="35"/>
  <application android:testOnly="true" android:allowBackup="false"/>
  <instrumentation android:name="$runner" android:targetPackage="$m02"/>
</manifest>
MANIFEST
"$tools/aapt2" link -o "$t/unsigned.apk" -I "$api" --manifest "$t/AndroidManifest.xml"
(cd "$t/dex"; zip -q "$t/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$t/unsigned.apk" "$t/aligned.apk"
"$tools/apksigner" sign --ks "$WORK_ENTRY_KEYSTORE" --ks-pass env:WORK_ENTRY_PASS --out "$out/plan-bound-test.apk" "$t/aligned.apk"
[[ "$(cert "$out/m02.apk")" == "$(cert "$out/plan-bound-test.apk")" && "$(cert "$out/m02.apk")" != "$WORK_CORE_SIGNER_SHA256" ]]
"$tools/aapt2" dump xmltree --file AndroidManifest.xml "$out/plan-bound-test.apk" > "$t/check"
grep -Eq 'testOnly\([^)]*\)=true' "$t/check"
if grep -Eq 'uses-permission|E: (activity|provider|service)' "$t/check"; then exit 1; fi
for role in core m02; do
    "$tools/aapt2" dump xmltree --file AndroidManifest.xml "$out/$role.apk" > "$t/$role.manifest"
    grep -Fq org.glukopapa.v4.lite.core.attempts "$t/$role.manifest"
    if grep -Eq 'internalLedgerV2|REQUEST_INSTALL_PACKAGES|WorkingV2DetailActivity|WorkCoreV1FilesActivity' "$t/$role.manifest"; then exit 1; fi
done
grep -Fq org.glukopapa.v4.lite.internalBoundV1 "$t/core.manifest"
grep -Fq org.glukopapa.v4.lite.internalAttemptV2 "$t/m02.manifest"
echo 'PASS dedicated isolated CORE V1 bound endpoint, matching bound M02 signer, separate testOnly instrumentation'
