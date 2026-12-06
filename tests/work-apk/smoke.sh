#!/usr/bin/env bash
# Temporary comparator APKs never leave this test. These are not WORK artifacts.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${ANDROID_SDK_ROOT:?}" "${JAVA_HOME:?}"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
android="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT
export WORK_GATE_TEST_PASS=temporary-gate-verification
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$t/local.p12" -storetype PKCS12 \
  -storepass:env WORK_GATE_TEST_PASS -alias probe -dname 'CN=Temporary Packaging Comparator' -validity 1 >/dev/null
pin="$("$JAVA_HOME/bin/keytool" -exportcert -keystore "$t/local.p12" -storepass:env WORK_GATE_TEST_PASS -alias probe | sha256sum | cut -d ' ' -f 1)"
printf 'class PackagingComparator {}\n' > "$t/PackagingComparator.java"
"$JAVA_HOME/bin/javac" --release 17 -d "$t" "$t/PackagingComparator.java"
"$tools/d8" --min-api 34 --lib "$android" --output "$t" "$t/PackagingComparator.class"
cat > "$t/AndroidManifest.xml" <<'MANIFEST'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.glukopapa.v4.lite.m01">
  <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="35" />
  <application android:allowBackup="false" />
</manifest>
MANIFEST
build() {
  "$tools/aapt2" link -o "$t/$1-unsigned.apk" -I "$android" --manifest "$t/AndroidManifest.xml" "${@:2}"
  (cd "$t"; zip -q "$t/$1-unsigned.apk" classes.dex)
  "$tools/zipalign" -f 4 "$t/$1-unsigned.apk" "$t/$1-aligned.apk"
  "$tools/apksigner" sign --ks "$t/local.p12" --ks-pass env:WORK_GATE_TEST_PASS --out "$t/$1.apk" "$t/$1-aligned.apk"
}
check() {
  python3 tests/work-apk/check.py "$1" "$2" --build-tools "$tools" --signer "$3"
}
reject() {
  local expected="$1" out
  shift
  if out="$(check "$@" 2>&1)"; then echo "unexpected PASS"; exit 1; fi
  [[ "$out" == *"$expected"* ]]
  echo "$out"
}
build clean
check m01 "$t/clean.apk" "$pin"
reject 'unexpected WORK package name' core "$t/clean.apk" "$pin"
reject 'does not match' m01 "$t/clean.apk" "$(printf '0%.0s' {1..64})"
mkdir "$t/assets"
printf '[]\n' > "$t/assets/demo.json"
build demo -A "$t/assets"
reject 'test/demo marker' m01 "$t/demo.apk" "$pin"
rm "$t/assets/demo.json"
touch "$t/assets/records.sqlite"
build populated -A "$t/assets"
reject 'preloaded database' m01 "$t/populated.apk" "$pin"
sed -i 's/allowBackup="false"/allowBackup="false" android:debuggable="true"/' "$t/AndroidManifest.xml"
build debug
reject 'unsafe manifest flag: debuggable' m01 "$t/debug.apk" "$pin"
echo 'PASS 6/6 packaging guard controls (no WORK release claimed)'
