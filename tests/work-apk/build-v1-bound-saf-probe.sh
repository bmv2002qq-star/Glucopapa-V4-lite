#!/usr/bin/env bash
# Disposable synthetic emulator APKs only. No signing keys are published or copied to the output.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?New output directory}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
out="$(realpath -m "$1")"
[[ ! -e "$out" ]]
check_tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT
export WORK_ENTRY_ALIAS=validation WORK_ENTRY_PASS=temporary-v1-bound-saf-validation
export WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" WORK_M01_ALIAS="$WORK_ENTRY_ALIAS"
export WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_M01_PASS="$WORK_ENTRY_PASS"
export WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=1
unset WORK_V1_BOUND_PROBE WORK_RESTORE_UI_PROBE WORK_UPDATE_UI_PROBE WORK_INSTALL_UI_PROBE WORK_LEDGER_V2_TRIAL WORK_ENTRY_BOUND_TRIAL
for role in core m01 m02 m03; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$t/$role.p12" \
    -storepass:env WORK_ENTRY_PASS -alias "$WORK_ENTRY_ALIAS" -dname "CN=Temporary V1 SAF validation $role" -validity 2 >/dev/null
done
pin() { "$JAVA_HOME/bin/keytool" -exportcert -keystore "$t/$1.p12" -storepass:env WORK_ENTRY_PASS \
  -alias "$WORK_ENTRY_ALIAS" | sha256sum | cut -d ' ' -f 1; }
export WORK_CORE_KEYSTORE="$t/core.p12" WORK_M01_KEYSTORE="$t/m01.p12"
export WORK_CORE_SIGNER_SHA256="$(pin core)" WORK_M02_SIGNER_SHA256="$(pin m02)" WORK_M03_SIGNER_SHA256="$(pin m03)"
export WORK_PEER_SIGNER_SHA256="$(pin m01)"
WORK_V1_BOUND_PROBE=saf WORK_CORE_VERSION_CODE=2 bash tools/build-work-pair.sh "$out/qa" core
if WORK_V1_BOUND_PROBE=true WORK_RESTORE_UI_PROBE=true bash tools/build-work-pair.sh "$t/mixed" core; then
  echo 'Invalid independent trial-flag combination built' >&2
  exit 1
fi
if WORK_V1_BOUND_PROBE=saf WORK_INSTALL_UI_PROBE=true bash tools/build-work-pair.sh "$t/installer" core; then
  echo 'Isolated restore trial unexpectedly accepted installer' >&2
  exit 1
fi
bash tools/build-work-pair.sh "$out/ordinary"
cp "$out/ordinary/m01.apk" "$out/qa/m01.apk"
for role in m02 m03; do
  WORK_ENTRY_BOUND_TRIAL=true WORK_ENTRY_KEYSTORE="$t/$role.p12" WORK_ENTRY_VERSION_CODE=2 \
    bash tools/build-work-entry.sh "$role" "$out/qa"
done
python3 tests/work-apk/check-v1-bound-saf-probe.py "$out/ordinary/core.apk" "$out/qa" "$check_tools"
PROBE_CORE_KEY="$t/core.p12" bash tests/work-apk/transfer/build-instrument.sh "$out/qa"
PROBE_M03_KEY="$t/m03.p12" bash tests/work-apk/input-driver/build.sh "$out/qa"
