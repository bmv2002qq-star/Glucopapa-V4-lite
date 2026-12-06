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
