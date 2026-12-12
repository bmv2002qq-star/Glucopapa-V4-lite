#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
umask 077
out=$(realpath -m "${1:?new output directory}")
mkdir "$out"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
platform="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
export WORK_CORE_PASS=$(openssl rand -hex 32)
export WORK_CORE_KEYSTORE="$tmp/disposable.p12" WORK_CORE_ALIAS=validation WORK_CORE_VERSION_CODE=2
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -alias validation -keystore "$WORK_CORE_KEYSTORE" -storepass:env WORK_CORE_PASS -validity 2 -dname CN=Disposable
pin(){ python3 -c 'import json,sys;print(json.load(open("release/signing-pins.json"))[sys.argv[1]])' "$1"; }
# Public peer pins only. No companion APK or owner signing key enters the run.
for role in m01 foreign; do
    "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -alias validation -keystore "$tmp/$role.p12" -storepass:env WORK_CORE_PASS -validity 2 -dname CN=DisposableModule
done
cert(){ "$JAVA_HOME/bin/keytool" -exportcert -alias validation -keystore "$1" -storepass:env WORK_CORE_PASS | sha256sum | cut -d ' ' -f 1; }
core_pin=$(cert "$WORK_CORE_KEYSTORE")
m01_pin=$(cert "$tmp/m01.p12")
export WORK_PEER_SIGNER_SHA256=$m01_pin WORK_M02_SIGNER_SHA256=$(pin m02) WORK_M03_SIGNER_SHA256=$(pin m03)
WORK_M01_FILE_INSTALL=true WORK_LEDGER_V2_FUNCTIONAL=true WORK_PERSONAL_RECOVERY_CORE=true bash tools/build-work-pair.sh "$out" core
mkdir "$tmp/classes" "$tmp/dex"
sources=core/working/java:core/working/app:contracts/src/main/java
"$JAVA_HOME/bin/javac" --release 17 -cp "$platform" -sourcepath "$sources" -d "$tmp/classes" tests/m01-file/Fixture.java
class=org/glukopapa/v4/lite/working/Fixture.class
"$JAVA_HOME/bin/jar" cf "$tmp/probe.jar" -C "$tmp/classes" "$class"
"$tools/d8" --release --min-api 34 --lib "$platform" --classpath "$tmp/classes" --output "$tmp/dex" "$tmp/probe.jar"
"$tools/aapt2" link -I "$platform" --manifest tests/m01-file/AndroidManifest.xml -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$WORK_CORE_KEYSTORE" --ks-pass env:WORK_CORE_PASS --out "$out/probe.apk" "$tmp/aligned.apk"
"$tools/apksigner" verify "$out/probe.apk"
for variant in first newer foreign; do
    role=m01
    version=1
    if [[ "$variant" != first ]]; then version=2; fi
    if [[ "$variant" == foreign ]]; then role=foreign; fi
    WORK_M01_KEYSTORE="$tmp/$role.p12" WORK_M01_ALIAS=validation WORK_M01_PASS="$WORK_CORE_PASS" \
        WORK_M01_VERSION_CODE="$version" WORK_PEER_SIGNER_SHA256="$core_pin" bash tools/build-work-pair.sh "$out/$variant" m01
done
