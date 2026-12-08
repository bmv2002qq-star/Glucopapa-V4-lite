#!/usr/bin/env bash
# Build only the isolated M06 fixture. No Gradle, CORE or WORK runtime inputs.
# PortionLedger also declares canonical record helpers; its two pure contracts are compile dependencies.
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${1:?output}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
mkdir -p "$1"; out="$(realpath "$1")"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
src=modules/m06/research/android
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/{ResultStamp,FactIntent,FactCodec}.java \
  modules/m06/research/java/{SyntheticInputGate,SyntheticCalcContract,SyntheticMealInput,SyntheticMealNutrition,SyntheticCgmInput,SyntheticIobAvailability,SyntheticCobInput,SyntheticSettingsInput}.java \
  modules/m04/research/java/{SyntheticResidual,SyntheticSnapshotResidual,SyntheticCobContract,SyntheticParameterBinding}.java \
  modules/m05/research/java/{SyntheticHistory,SyntheticHistoryAdmission,SyntheticIobContract}.java \
  core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/CgmIntake.java \
  modules/m02/domain/src/main/java/org/glukopapa/v4/lite/plate/PortionLedger.java \
  "$src/FixedCalcScenarios.java" "$src/FixtureCalcActivity.java"
"$JAVA_HOME/bin/jar" cf "$tmp/classes.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/classes.jar"
"$tools/aapt2" link -I "$api" --manifest "$src/AndroidManifest.xml" --version-code 6 --version-name 0.6-fixture -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
export M06_DISPOSABLE_PASS=temporary-emulator-fixture
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/fixture.p12" \
  -storetype PKCS12 -storepass:env M06_DISPOSABLE_PASS -alias fixture -dname "CN=Disposable M06 test" -validity 2 >/dev/null
"$tools/apksigner" sign --ks "$tmp/fixture.p12" --ks-key-alias fixture --ks-pass env:M06_DISPOSABLE_PASS \
  --out "$out/m06-fixture.apk" "$tmp/aligned.apk"
"$tools/apksigner" verify "$out/m06-fixture.apk"
permissions="$("$tools/aapt" dump permissions "$out/m06-fixture.apk")"
if grep -Eq 'uses-permission|uses-permission-sdk' <<<"$permissions"; then echo 'Unexpected permission' >&2; exit 1; fi
manifest="$("$tools/aapt" dump xmltree "$out/m06-fixture.apk" AndroidManifest.xml)"
grep -q 'android:testOnly.*0xffffffff' <<<"$manifest"
if grep -Eq 'E: (provider|receiver|service|queries|uses-permission)' <<<"$manifest"; then echo 'Unexpected external surface' >&2; exit 1; fi
python3 - "$out/m06-fixture.apk" <<'PY'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    assert [n for n in apk.namelist() if n.startswith("classes")]==["classes.dex"]
    dex=apk.read("classes.dex")
    assert all(s in dex for s in (b"SyntheticCalcContract", b"SyntheticMealInput", b"PortionLedger", b"SyntheticCgmInput", b"SyntheticIobAvailability", b"SyntheticHistoryAdmission", b"SyntheticCobInput", b"SyntheticSnapshotResidual", b"SyntheticSettingsInput"))
    for s in (b"Landroid/content/ContentResolver;",b"Landroid/database/sqlite/",b"Ljava/net/",b"Landroid/content/ContentProvider;",b"Ljava/io/FileOutputStream;",
              b"Lorg/glukopapa/v4/lite/working/",b"Lorg/glukopapa/v4/lite/g0/core/"):
        assert s not in dex, s
print("PASS isolated M06 APK manifest and DEX contain no data or network transport")
PY
