#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
base=tests/work-fact-stage
variant="${3:-stage}"
[[ "$variant" == stage || "$variant" == flow || "$variant" == typed ]]
mkdir -p "$2"; out="$(realpath "$2")"
if [[ "$1" == test ]]; then
  if [[ "$variant" != stage ]]; then exec python3 "$base/flow.py" "$out" "$variant"; fi
  provider=org.glukopapa.v4.lite.core.factstageprobe
  m02=org.glukopapa.v4.lite.m02; m03=org.glukopapa.v4.lite.m03
  [[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
  for p in "$provider" "$m02" "$m03"; do [[ -z "$(adb shell pm list packages "$p" | tr -d '\r')" ]]; done
  trap 'for p in "$provider" "$m02" "$m03"; do adb uninstall "$p" >/dev/null 2>&1 || true; done' EXIT
  adb install "$out/core.apk"
  for case in m02-denied m02 m03; do
    role="${case%%-*}"
    app="org.glukopapa.v4.lite.$role"
    if [[ "$case" == m02-denied ]]; then deny=yes; else deny=no; fi
    adb install "$out/$case.apk"
    adb shell am instrument -w -e deny "$deny" "$app/org.glukopapa.v4.lite.working.StageClientInstrument" | tee "$out/$case.txt"
    grep -q 'INSTRUMENTATION_RESULT: result=PASS' "$out/$case.txt"
    adb uninstall "$app"
    if [[ "$case" == m02 ]]; then adb uninstall "$provider"; adb install "$out/core.apk"; fi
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

keys=(core m02 m03)
if [[ "$variant" != stage ]]; then keys+=(m01); else keys+=(different); fi
for key in "${keys[@]}"; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/$key.p12" \
    -storetype PKCS12 -storepass:env JOURNAL_TEST_PASS -alias probe -dname "CN=Temporary staging test $key" -validity 1 >/dev/null
done
pin() { "$JAVA_HOME/bin/keytool" -exportcert -keystore "$tmp/$1.p12" -storepass:env JOURNAL_TEST_PASS -alias probe | sha256sum | cut -d ' ' -f 1; }
p2="$(pin m02)"; p3="$(pin m03)"
[[ "$p2" =~ ^[0-9a-f]{64}$ && "$p3" =~ ^[0-9a-f]{64}$ ]]
printf 'package org.glukopapa.v4.lite.working; final class StageProbePins { static final String M02="%s", M03="%s"; }\n' "$p2" "$p3" > "$tmp/StageProbePins.java"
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

codec=contracts/src/main/java/org/glukopapa/v4/lite/contract
work=core/working/java/org/glukopapa/v4/lite/working
server_manifest="$base/core.xml"
server_sources=()
if [[ "$variant" != stage ]]; then
  server_manifest="$base/flow-core.xml"
  p1="$(pin m01)"
  [[ "$p1" =~ ^[0-9a-f]{64}$ ]]
  printf 'package org.glukopapa.v4.lite.working; final class FlowJournalPin { static final String SHA="%s"; }\n' "$p1" > "$tmp/FlowJournalPin.java"
  server_sources=("$base/FlowOwnerActivity.java" "$base/FlowJournalProvider.java" "$tmp/FlowJournalPin.java")
fi
compile server "$server_manifest" core/working/assets "$codec/FactCodec.java" "$codec/FactIntent.java" \
  core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java "$work"/*.java "$base/StageProbeProvider.java" "$tmp/StageProbePins.java" "${server_sources[@]}"
sign server core core
for role in m02 m03; do
  if [[ "$variant" == typed ]]; then
    core_pin="$(pin core)"
    [[ "$core_pin" =~ ^[0-9a-f]{64}$ ]]
    printf 'package org.glukopapa.v4.lite.working; final class TypedCorePin { static final String SHA="%s"; }\n' "$core_pin" > "$tmp/TypedCorePin.java"
    sed -e "s/CLIENTROLE/$role/g" -e 's/StageClientInstrument/TypedOfferInstrument/g' "$base/client.xml" > "$tmp/$role.xml"
    compile "$role" "$tmp/$role.xml" "" "$codec/FactCodec.java" "$codec/FactIntent.java" "$work/WorkingFactPayload.java" \
      contracts/working/android/org/glukopapa/v4/lite/working/WorkingFactProposalClient.java "$base/TypedOfferInstrument.java" "$tmp/TypedCorePin.java"
  else
    sed "s/CLIENTROLE/$role/g" "$base/client.xml" > "$tmp/$role.xml"
    compile "$role" "$tmp/$role.xml" "" "$codec/FactCodec.java" "$codec/FactIntent.java" "$work/WorkingFactPayload.java" "$base/StageClientInstrument.java"
  fi
  sign "$role" "$role" "$role"
done
if [[ "$variant" != stage ]]; then
  compile m01 "$base/flow-journal.xml" "" "$base/FlowJournalInstrument.java"
  sign m01 m01 m01
else sign m02 different m02-denied; fi
