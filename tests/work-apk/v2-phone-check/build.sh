#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${1:?output}" "${ANDROID_SDK_ROOT:?}" "${JAVA_HOME:?}"
mkdir -p "$1"; out="$(realpath "$1")"
sdk="$ANDROID_SDK_ROOT"; api="$sdk/platforms/android-35/android.jar"; t="$sdk/build-tools/34.0.0"
src=tests/work-apk/v2-phone-check; cgm=core/cgm/src/main/java/org/glukopapa/v4/lite/cgm
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes"     "$cgm"/{CgmIntake,SgvJson,XdripSgvAdapter,XdripHttpReader}.java "$src/PhoneCheck.java"
"$JAVA_HOME/bin/jar" cf "$tmp/classes.jar" -C "$tmp/classes" .
"$t/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/classes.jar"
"$t/aapt2" compile --dir core/working/res -o "$tmp/resources.zip"
"$t/aapt2" link -I "$api" --manifest "$src/AndroidManifest.xml" --version-code 1 --version-name 1.0     -R "$tmp/resources.zip" --auto-add-overlay -o "$tmp/unsigned.apk"
(cd "$tmp/dex"; zip -q "$tmp/unsigned.apk" classes.dex)
"$t/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
export GP4_PHONE_CHECK_PASS=disposable-build-only
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -validity 30 -keystore "$tmp/key.p12"     -storetype PKCS12 -storepass:env GP4_PHONE_CHECK_PASS -alias phone -dname "CN=Glucopapa separate diagnostic"
"$t/apksigner" sign --ks "$tmp/key.p12" --ks-key-alias phone --ks-pass env:GP4_PHONE_CHECK_PASS     --out "$out/xDrip-V2-Phone-Check.apk" "$tmp/aligned.apk"
"$t/apksigner" verify "$out/xDrip-V2-Phone-Check.apk"
manifest="$("$t/aapt" dump xmltree "$out/xDrip-V2-Phone-Check.apk" AndroidManifest.xml)"
grep -Fq 'org.glukopapa.v4.lite.webphonecheck' <<<"$manifest"
if grep -Eq 'E: (provider|receiver|service|instrumentation)' <<<"$manifest"; then exit 1; fi
python3 - "$out/xDrip-V2-Phone-Check.apk" <<'PY'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    dex=apk.read("classes.dex")
    assert b"XdripHttpReader" in dex and b"readLatestV2" in dex
    assert not any(s in dex for s in (b"Landroid/database/sqlite/", b"CoreFactLedger", b"WorkingCgmStore", b"getSharedPreferences"))
PY
(cd "$out"; sha256sum xDrip-V2-Phone-Check.apk > SHA256.txt)
