#!/usr/bin/env bash
# Independently signed disposable release-shaped personal recording mode; no private keys.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?Output directory}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
[[ $# -le 2 && ( $# -eq 1 || "$2" == --core-update-fixture ) ]]
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
export WORK_ENTRY_ALIAS=validation WORK_ENTRY_PASS=temporary-personal-validation
for role in core m01 m02 m03; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/$role.p12" -storetype PKCS12 \
    -storepass:env WORK_ENTRY_PASS -alias "$WORK_ENTRY_ALIAS" -dname "CN=Disposable personal $role" -validity 2 >/dev/null
done
pin() { "$JAVA_HOME/bin/keytool" -exportcert -keystore "$tmp/$1.p12" -storepass:env WORK_ENTRY_PASS \
  -alias "$WORK_ENTRY_ALIAS" | sha256sum | cut -d ' ' -f 1; }
export WORK_CORE_SIGNER_SHA256="$(pin core)" WORK_M02_SIGNER_SHA256="$(pin m02)" WORK_M03_SIGNER_SHA256="$(pin m03)"
WORK_M01_KEYSTORE="$tmp/m01.p12" WORK_M01_ALIAS="$WORK_ENTRY_ALIAS" WORK_M01_PASS="$WORK_ENTRY_PASS" \
  WORK_PEER_SIGNER_SHA256="$WORK_CORE_SIGNER_SHA256" WORK_M01_VERSION_CODE=1 bash tools/build-work-pair.sh "$tmp/personal-m01" m01
WORK_LEDGER_V2_FUNCTIONAL=true WORK_PERSONAL_RECOVERY_CORE=true WORK_CORE_KEYSTORE="$tmp/core.p12" \
  WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_CORE_VERSION_CODE=2 \
  WORK_PEER_SIGNER_SHA256="$(pin m01)" bash tools/build-work-pair.sh "$tmp/personal-core" core
# Each lower invocation requires neither paired APK to exist in its own output.
mkdir -p "$1"
[[ ! -e "$1/core.apk" && ! -e "$1/m01.apk" && ! -e "$1/m02.apk" && ! -e "$1/m03.apk" ]]
cp "$tmp/personal-core/core.apk" "$tmp/personal-m01/m01.apk" "$1/"
for role in m02 m03; do
  WORK_PERSONAL_RECOVERY_ENTRY=true WORK_ENTRY_KEYSTORE="$tmp/$role.p12" WORK_ENTRY_VERSION_CODE=2 \
    bash tools/build-work-entry.sh "$role" "$1"
done

if [[ "${2:-}" == --core-update-fixture ]]; then
  WORK_LEDGER_V2_FUNCTIONAL=true WORK_PERSONAL_RECOVERY_CORE=true WORK_CORE_KEYSTORE="$tmp/core.p12" \
    WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_CORE_VERSION_CODE=3 \
    WORK_PEER_SIGNER_SHA256="$(pin m01)" bash tools/build-work-pair.sh "$tmp/personal-core-next" core
  build_tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
  signer() {
    "$build_tools/apksigner" verify --print-certs "$1" |
      sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
  }
  [[ "$(signer "$1/core.apk")" == "$WORK_CORE_SIGNER_SHA256" ]]
  [[ "$(signer "$tmp/personal-core-next/core.apk")" == "$WORK_CORE_SIGNER_SHA256" ]]
  "$build_tools/aapt2" dump badging "$1/core.apk" | grep -E "^package:.*versionCode='2'" >/dev/null
  "$build_tools/aapt2" dump badging "$tmp/personal-core-next/core.apk" | grep -E "^package:.*versionCode='3'" >/dev/null
  cp "$tmp/personal-core-next/core.apk" "$1/core-next.apk"
fi
