#!/usr/bin/env bash
# Build only the isolated M04 fixture. No Gradle, CORE or WORK source/class inputs.
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${1:?output}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
mkdir -p "$1"; out="$(realpath "$1")"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
src=modules/m04/research/android
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex"
profile="${2:-contract}"
dex_deps=()
link_assets=()
apk_name=m04-fixture.apk
if [[ "$profile" == numeric ]]; then
  src=modules/m04/research/numeric-android
  math="$tmp/commons.jar"
  artifact=org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar
  digest=1e56d7b058d28b65abd256b8458e3885b674c1d588fa43cd7d1cbb9c7ef2b308
  for root in https://repo.maven.apache.org/maven2 https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
    if curl --proto '=https' -fsS --connect-timeout 10 --max-time 30 "$root/$artifact" -o "$math.tmp" &&
       printf '%s  %s\n' "$digest" "$math.tmp" | sha256sum -c -; then
      mv "$math.tmp" "$math"; break
    fi
  done
  test -s "$math"
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api:$math" -d "$tmp/classes" \
    modules/m04/research/numeric/{FixtureCob,CobCurves}.java "$src/NumericCobActivity.java"
  mkdir -p "$tmp/assets"
  unzip -p "$math" META-INF/LICENSE.txt > "$tmp/assets/Apache-Commons-Math-LICENSE.txt"
  unzip -p "$math" META-INF/NOTICE.txt > "$tmp/assets/Apache-Commons-Math-NOTICE.txt"
  cp modules/m04/research/numeric/LICENSE-LoopKit.txt "$tmp/assets/"
  link_assets=(-A "$tmp/assets")
  dex_deps=("$math")
  apk_name=m04-numeric-fixture.apk
elif [[ "$profile" == contract ]]; then
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" \
    modules/m04/research/java/{SyntheticResidual,SyntheticSnapshotResidual,SyntheticCobContract}.java \
    "$src/FixtureCobActivity.java"
else
  echo 'Unsupported M04 fixture profile' >&2; exit 1
fi
"$JAVA_HOME/bin/jar" cf "$tmp/classes.jar" -C "$tmp/classes" .
if [[ "$profile" == numeric ]]; then
  # Retain only classes reachable from the launcher. The full third-party JAR contains unrelated
  # java.net references and must not ship, even in this emulator-only fixture.
  cat > "$tmp/reachable.pro" <<'RULES'
-dontobfuscate
-dontoptimize
-keep class org.glukopapa.v4.lite.research.cobnumeric.NumericCobActivity {
    public <init>();
    protected void onCreate(android.os.Bundle);
}
RULES
  "$JAVA_HOME/bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 34 \
    --lib "$api" --pg-conf "$tmp/reachable.pro" --output "$tmp/dex" "$tmp/classes.jar" "${dex_deps[@]}"
else
  "$tools/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/classes.jar"
fi
"$tools/aapt2" link -I "$api" "${link_assets[@]}" --manifest "$src/AndroidManifest.xml" --version-code 1 --version-name 0.1-fixture -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
export M04_DISPOSABLE_PASS=temporary-emulator-fixture
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/fixture.p12" \
  -storetype PKCS12 -storepass:env M04_DISPOSABLE_PASS -alias fixture -dname "CN=Disposable M04 test" -validity 2 >/dev/null
"$tools/apksigner" sign --ks "$tmp/fixture.p12" --ks-key-alias fixture --ks-pass env:M04_DISPOSABLE_PASS \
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
        assert b"NumericCobActivity" in dex and b"FixtureCob" in dex
        assert set(n for n in apk.namelist() if n.startswith("assets/"))=={
            "assets/Apache-Commons-Math-LICENSE.txt","assets/Apache-Commons-Math-NOTICE.txt","assets/LICENSE-LoopKit.txt"}
        assert b"Lorg/apache/commons/math3/special/Gamma;" in dex
    else:
        assert b"SyntheticCobContract" in dex
    for s in (b"Landroid/content/ContentResolver;",b"Landroid/database/sqlite/",b"Ljava/net/",
              b"Lorg/glukopapa/v4/lite/working/",b"Lorg/glukopapa/v4/lite/g0/core/",b"Lorg/glukopapa/v4/lite/research/calc/"):
        assert s not in dex, s
print("PASS isolated M04 APK manifest and DEX contain no data or network transport")
PY
