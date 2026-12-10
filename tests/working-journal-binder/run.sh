#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
base=tests/working-journal-binder
variant="${3:-binder}"
midnight=false
if [[ "$variant" == midnighthome ]]; then variant=sparsehome; midnight=true; fi
[[ "$variant" == binder || "$variant" == ui || "$variant" == largeui || "$variant" == rangeui || "$variant" == sparseui || "$variant" == sparsehome ]]
mkdir -p "$2"; out="$(realpath "$2")"
if [[ "$1" == test ]]; then
  target=org.glukopapa.v4.lite.m01
  provider=org.glukopapa.v4.lite.core.portprobe
  if [[ "$variant" == sparsehome ]]; then provider=org.glukopapa.v4.lite.core; fi
  # Never replace an existing application or touch any existing device data.
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
  if [[ "$variant" == sparsehome ]]; then [[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == 36 ]]; fi
  [[ -z "$(adb shell pm list packages "$target" | tr -d '\r')" ]]
  [[ -z "$(adb shell pm list packages "$provider" | tr -d '\r')" ]]
  trap 'adb uninstall "$target" >/dev/null 2>&1 || true; adb uninstall "$provider" >/dev/null 2>&1 || true' EXIT
  adb install "$out/core.apk"
  if [[ "$variant" == ui || "$variant" == largeui || "$variant" == rangeui || "$variant" == sparseui || "$variant" == sparsehome ]]; then
    adb install "$out/client-ui.apk"
    adb shell am instrument -w "$target/org.glukopapa.v4.lite.m01.JournalScreenInstrument" | tee "$out/screen.txt"
    grep -q 'INSTRUMENTATION_RESULT: result=PASS' "$out/screen.txt"
    exit 0
  fi
  for kind in denied permitted; do
    adb install "$out/client-$kind.apk"
    adb shell am instrument -w -e case "$kind" "$target/org.glukopapa.v4.lite.working.JournalBinderInstrument" | tee "$out/$kind.txt"
    grep -q 'INSTRUMENTATION_RESULT: result=PASS' "$out/$kind.txt"
    adb uninstall "$target"
  done
  exit 0
fi
[[ "$1" == build ]]
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${sdk:?}" "${JAVA_HOME:?}"
tools="$sdk/build-tools/34.0.0"
platform="$sdk/platforms/android-35/android.jar"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
export JOURNAL_TEST_PASS=temporary-journal-binder-probe
keys=(core allowed)
if [[ "$variant" == binder ]]; then keys+=(other); fi
for key in "${keys[@]}"; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/$key.p12" \
    -storetype PKCS12 -storepass:env JOURNAL_TEST_PASS -alias probe -dname "CN=Test only $key" -validity 1 >/dev/null
done
pin="$("$JAVA_HOME/bin/keytool" -exportcert -keystore "$tmp/allowed.p12" -storepass:env JOURNAL_TEST_PASS -alias probe | sha256sum | cut -d ' ' -f 1)"
[[ "$pin" =~ ^[0-9a-f]{64}$ ]]
large=false
if [[ "$variant" == largeui ]]; then large=true; fi
range=false
sparse=false
if [[ "$variant" == sparseui || "$variant" == sparsehome ]]; then sparse=true; fi
home=false
if [[ "$variant" == sparsehome ]]; then home=true; fi
if [[ "$variant" == rangeui ]]; then range=true; fi
printf 'package org.glukopapa.v4.lite.working; final class ProbePin { static final String SHA="%s"; static final boolean LARGE=%s; static final boolean RANGE=%s; static final boolean SPARSE=%s; static final boolean HOME=%s; static final boolean MIDNIGHT=%s; }\n' "$pin" "$large" "$range" "$sparse" "$home" "$midnight" > "$tmp/ProbePin.java"
compile() {
  local name="$1" manifest="$2" source_assets="$3"; shift 3
  mkdir -p "$tmp/$name/classes" "$tmp/$name/dex"
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$platform" -d "$tmp/$name/classes" "$@"
  "$JAVA_HOME/bin/jar" cf "$tmp/$name.jar" -C "$tmp/$name/classes" .
  "$tools/d8" --release --min-api 34 --lib "$platform" --output "$tmp/$name/dex" "$tmp/$name.jar"
  local assets=()
  if [[ -n "$source_assets" ]]; then assets=(-A "$source_assets"); fi
  "$tools/aapt2" link -o "$tmp/$name-unsigned.apk" -I "$platform" "${assets[@]}" --manifest "$manifest"
  (cd "$tmp/$name/dex" && zip -q "$tmp/$name-unsigned.apk" classes*.dex)
  "$tools/zipalign" -f 4 "$tmp/$name-unsigned.apk" "$tmp/$name.apk"
}
sign() {
  "$tools/apksigner" sign --ks "$tmp/$2.p12" --ks-pass env:JOURNAL_TEST_PASS --out "$out/$3.apk" "$tmp/$1.apk"
  "$tools/apksigner" verify "$out/$3.apk"
}
server_manifest="$base/core.xml"
client_manifest="$base/client-ui.xml"
launcher=()
if [[ "$variant" == sparsehome ]]; then
  server_manifest="$base/core-sparse-home.xml"
  client_manifest="$tmp/client-ui.xml"
  sed 's/org.glukopapa.v4.lite.core.portprobe.journal/org.glukopapa.v4.lite.core.journal/' "$base/client-ui.xml" > "$client_manifest"
  launcher+=("$base/WorkCoreActivity.java")
fi
mkdir "$tmp/ledger-assets"
cp core/working/assets/*.sql core/working/correction/assets/v4-correction-migrate-v1-v2.sql "$tmp/ledger-assets/"
compile server "$server_manifest" "$tmp/ledger-assets" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/{FactCodec,FactIntent}.java \
  core/correction/src/main/java/org/glukopapa/v4/lite/correction/CorrectionCodec.java \
  core/working/correction/org/glukopapa/v4/lite/working/WorkingCorrection{Migration,Preview,Writer,Projection,JournalProjection}.java \
  core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java \
  core/working/java/org/glukopapa/v4/lite/working/*.java "$base/ProbeJournalProvider.java" "$tmp/ProbePin.java" "${launcher[@]}"
sign server core core
if [[ "$variant" == ui || "$variant" == largeui || "$variant" == rangeui || "$variant" == sparseui || "$variant" == sparsehome ]]; then
  core_pin="$("$JAVA_HOME/bin/keytool" -exportcert -keystore "$tmp/core.p12" -storepass:env JOURNAL_TEST_PASS -alias probe | sha256sum | cut -d ' ' -f 1)"
  [[ "$core_pin" =~ ^[0-9a-f]{64}$ ]]
  printf 'package org.glukopapa.v4.lite.m01; final class ProbeServerPin { static final String SHA="%s"; static final boolean LARGE=%s; static final boolean RANGE=%s; static final boolean SPARSE=%s; static final boolean HOME=%s; static final boolean MIDNIGHT=%s; }\n' "$core_pin" "$large" "$range" "$sparse" "$home" "$midnight" > "$tmp/ProbeServerPin.java"
  compile client "$client_manifest" "" modules/m01/working/android/org/glukopapa/v4/lite/m01/*.java     "$base/ProbeJournalActivity.java" "$base/JournalScreenInstrument.java" "$tmp/ProbeServerPin.java"
  sign client allowed client-ui
else
  compile client "$base/client.xml" "" "$base/JournalBinderInstrument.java"
  sign client allowed client-permitted
  sign client other client-denied
fi
