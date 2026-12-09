#!/usr/bin/env bash
# Build only the isolated M05 fixture. No Gradle, CORE or WORK source/class inputs.
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${1:?output}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
mkdir -p "$1"; out="$(realpath "$1")"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
src=modules/m05/research/android
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
profile="${2:-contract}"
apk_name=m05-fixture.apk
link_assets=()
if [[ "$profile" == numeric ]]; then
  src=modules/m05/research/numeric-android
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" \
    modules/m05/research/java/{SyntheticHistory,SyntheticHistoryAdmission}.java \
    modules/m05/research/numeric/{FixtureIob,IobCurve}.java "$src/NumericIobActivity.java"
  mkdir -p "$tmp/assets"
  cp modules/m05/research/numeric/LICENSE-OpenAPS.txt "$tmp/assets/"
  link_assets=(-A "$tmp/assets")
  apk_name=m05-numeric-fixture.apk
elif [[ "$profile" == contract ]]; then
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" \
    contracts/src/main/java/org/glukopapa/v4/lite/contract/ResultStamp.java \
    modules/m05/research/java/{SyntheticHistory,SyntheticHistoryAdmission,SyntheticIobContract}.java \
    "$src/FixtureIobActivity.java"
else
  echo 'Unsupported M05 fixture profile' >&2; exit 1
fi
"$JAVA_HOME/bin/jar" cf "$tmp/classes.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/classes.jar"
"$tools/aapt2" link -I "$api" "${link_assets[@]}" --manifest "$src/AndroidManifest.xml" --version-code 1 --version-name 0.1-fixture -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
export M05_DISPOSABLE_PASS=temporary-emulator-fixture
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/fixture.p12" \
  -storetype PKCS12 -storepass:env M05_DISPOSABLE_PASS -alias fixture -dname "CN=Disposable M05 test" -validity 2 >/dev/null
"$tools/apksigner" sign --ks "$tmp/fixture.p12" --ks-key-alias fixture --ks-pass env:M05_DISPOSABLE_PASS \
  --out "$out/$apk_name" "$tmp/aligned.apk"
"$tools/apksigner" verify "$out/$apk_name"
permissions="$("$tools/aapt" dump permissions "$out/$apk_name")"
if grep -Eq 'uses-permission|uses-permission-sdk' <<<"$permissions"; then echo 'Unexpected permission' >&2; exit 1; fi
manifest="$("$tools/aapt" dump xmltree "$out/$apk_name" AndroidManifest.xml)"
grep -q 'android:testOnly.*0xffffffff' <<<"$manifest"
if grep -Eq 'E: (provider|receiver|service|queries|uses-permission)' <<<"$manifest"; then echo 'Unexpected external surface' >&2; exit 1; fi
python3 - "$out/$apk_name" "$profile" <<'PY'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    assert [n for n in apk.namelist() if n.startswith("classes")]==["classes.dex"]
    dex=apk.read("classes.dex")
    if sys.argv[2]=="numeric":
        assert b"NumericIobActivity" in dex and b"FixtureIob" in dex
        assert set(n for n in apk.namelist() if n.startswith("assets/"))=={"assets/LICENSE-OpenAPS.txt"}
    else:
        assert b"SyntheticIobContract" in dex
    for s in (b"Landroid/content/ContentResolver;",b"Landroid/database/sqlite/",b"Ljava/net/",
              b"Lorg/glukopapa/v4/lite/working/",b"Lorg/glukopapa/v4/lite/g0/core/",b"Lorg/glukopapa/v4/lite/research/calc/",b"Lorg/glukopapa/v4/lite/research/cob/"):
        assert s not in dex, s
print("PASS isolated M05 APK manifest and DEX contain no data or network transport")
PY
