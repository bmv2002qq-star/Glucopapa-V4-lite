#!/usr/bin/env bash
# Only disposable Android emulator APKs. Wrong signer is a separate explicit comparator.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?Output directory}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
WORK_UPDATE_UI_PROBE=true bash tests/work-apk/build-probe.sh "$1" upgrade
t="$(mktemp -d)";trap 'rm -rf "$t"' EXIT
export WORK_M01_PASS=temporary-update-comparator WORK_M01_ALIAS=comparator
export WORK_M01_KEYSTORE="$t/comparator.p12" WORK_M01_VERSION_CODE=3
"$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$WORK_M01_KEYSTORE" \
  -storetype PKCS12 -storepass:env WORK_M01_PASS -alias "$WORK_M01_ALIAS" -dname "CN=Temporary wrong module signer" -validity 2 >/dev/null
export WORK_PEER_SIGNER_SHA256="$("$ANDROID_SDK_ROOT/build-tools/34.0.0/apksigner" verify --print-certs "$1/core.apk" |
    sed -n 's/^Signer #1 certificate SHA-256 digest: //p')"
bash tools/build-work-pair.sh "$1/other" m01
"$JAVA_HOME/bin/javac" -d "$t" core/working/java/org/glukopapa/v4/lite/working/WorkModuleUpdatePolicy.java \
  tests/work-apk/WorkModuleUpdatePolicyTest.java
"$JAVA_HOME/bin/java" -cp "$t" org.glukopapa.v4.lite.working.WorkModuleUpdatePolicyTest
