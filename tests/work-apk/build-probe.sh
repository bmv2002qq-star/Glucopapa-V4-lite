#!/usr/bin/env bash
# Ephemeral certificates solely for build/Android smoke. Never distribute these APKs.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?Output directory}" "${JAVA_HOME:?}"
t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT
export WORK_CORE_KEYSTORE="$t/core.p12" WORK_M01_KEYSTORE="$t/m01.p12"
export WORK_CORE_ALIAS=buildprobe WORK_M01_ALIAS=buildprobe
export WORK_CORE_PASS=temporary-work-probe WORK_M01_PASS=temporary-work-probe
export WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=1
for role in core m01; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$t/$role.p12" \
    -storetype PKCS12 -storepass:env WORK_CORE_PASS -alias buildprobe -dname "CN=Temporary WORK validation $role" -validity 2 >/dev/null
done
bash tools/build-work-pair.sh "$1"

if [[ "${2:-}" == upgrade ]]; then
  : "${ANDROID_SDK_ROOT:?}"
  at=("$ANDROID_SDK_ROOT/build-tools/34.0.0/aapt2")
  sg=("$ANDROID_SDK_ROOT/build-tools/34.0.0/apksigner")
  core_pin="$("$JAVA_HOME/bin/keytool" -exportcert -keystore "$WORK_CORE_KEYSTORE" -storepass:env WORK_CORE_PASS -alias "$WORK_CORE_ALIAS" | sha256sum | cut -d ' ' -f 1)"
  before="$(sha256sum "$1/core.apk")"
  env -u WORK_CORE_KEYSTORE -u WORK_CORE_ALIAS -u WORK_CORE_PASS -u WORK_CORE_VERSION_CODE \
    WORK_PEER_SIGNER_SHA256="$core_pin" WORK_M01_VERSION_CODE=2 bash tools/build-work-pair.sh "$1/upgrade" m01
  [[ ! -e "$1/upgrade/core.apk" && "$before" == "$(sha256sum "$1/core.apk")" ]]
  "${at[@]}" dump badging "$1/upgrade/m01.apk" | grep -F "versionCode='2'" >/dev/null
  cert() { "${sg[@]}" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
  [[ "$(cert "$1/m01.apk")" == "$(cert "$1/upgrade/m01.apk")" ]]
  if env -u WORK_PEER_SIGNER_SHA256 bash tools/build-work-pair.sh "$1/missing-peer" m01 2>/dev/null; then
    echo 'Single APK unexpectedly built without approved peer fingerprint' >&2
    exit 1
  fi
  echo 'PASS M01-only build without CORE key, same signer, version 2, CORE bytes unchanged; missing pin refused'
fi
