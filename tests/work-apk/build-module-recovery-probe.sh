#!/usr/bin/env bash
# Real manifests and no fixtures in artifacts. Keys here are solely for emulator validation.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?Output directory}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
export WORK_ENTRY_ALIAS=validation WORK_ENTRY_PASS=temporary-build-validation
for role in core m01 m02 m03; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/$role.p12" -storetype PKCS12 \
    -storepass:env WORK_ENTRY_PASS -alias "$WORK_ENTRY_ALIAS" -dname "CN=Temporary validation $role" -validity 2 >/dev/null
done
pin() { "$JAVA_HOME/bin/keytool" -exportcert -keystore "$tmp/$1.p12" -storepass:env WORK_ENTRY_PASS \
  -alias "$WORK_ENTRY_ALIAS" | sha256sum | cut -d ' ' -f 1; }
export WORK_CORE_SIGNER_SHA256="$(pin core)" WORK_M02_SIGNER_SHA256="$(pin m02)" WORK_M03_SIGNER_SHA256="$(pin m03)"
WORK_CORE_KEYSTORE="$tmp/core.p12" WORK_M01_KEYSTORE="$tmp/m01.p12" WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" \
  WORK_M01_ALIAS="$WORK_ENTRY_ALIAS" WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_M01_PASS="$WORK_ENTRY_PASS" \
  WORK_INSTALL_UI_PROBE=true WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=2 bash tools/build-work-pair.sh "$1"
for role in m02 m03; do
  WORK_ENTRY_KEYSTORE="$tmp/$role.p12" WORK_ENTRY_VERSION_CODE=1 bash tools/build-work-entry.sh "$role" "$1"
done
WORK_M01_KEYSTORE="$tmp/m01.p12" WORK_M01_ALIAS="$WORK_ENTRY_ALIAS" WORK_M01_PASS="$WORK_ENTRY_PASS" \
  WORK_PEER_SIGNER_SHA256="$WORK_CORE_SIGNER_SHA256" WORK_M01_VERSION_CODE=3 \
  bash tools/build-work-pair.sh "$1/recovery" m01
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
for version in 2 3; do
  apk="$1/m01.apk"
  [[ "$version" == 2 ]] || apk="$1/recovery/m01.apk"
  "$tools/aapt2" dump badging "$apk" > "$tmp/badging"
  grep -F "package: name='org.glukopapa.v4.lite.m01' versionCode='$version'" "$tmp/badging"
  "$tools/apksigner" verify --print-certs "$apk" > "$tmp/signers"
  grep -Fx "Signer #1 certificate SHA-256 digest: $(pin m01)" "$tmp/signers"
  [[ "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' "$tmp/signers")" == 1 ]]
done
if cmp -s "$1/m01.apk" "$1/recovery/m01.apk"; then exit 1; fi
