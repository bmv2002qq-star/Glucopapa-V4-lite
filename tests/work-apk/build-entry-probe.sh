#!/usr/bin/env bash
# Real manifests and no fixtures in artifacts. Keys here are solely for emulator validation.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?Output directory}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
functional_restore_q="${WORK_FUNCTIONAL_BOUND_RESTORE_QA:-false}"
first_restore_q="${WORK_FUNCTIONAL_FIRST_RESTORE_QA:-false}"
[[ "$first_restore_q" == false || "$first_restore_q" == true ]]
if [[ "$first_restore_q" == true ]]; then [[ "$functional_restore_q" == true && "${2:-}" == functional-bound ]]; fi
unset WORK_FUNCTIONAL_FIRST_RESTORE_QA
[[ "$functional_restore_q" == false || "$functional_restore_q" == true ]]
if [[ "$functional_restore_q" == true && "${2:-}" != functional-bound ]]; then
  echo "Restore QA is limited to the functional bound fixture." >&2
  exit 2
fi
unset WORK_FUNCTIONAL_BOUND_RESTORE_QA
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
if [[ "${2:-}" == functional-meal-picker || "${2:-}" == functional-journal-head || "${2:-}" == functional-journal-live ]]; then
  WORK_M01_KEYSTORE="$tmp/m01.p12" WORK_M01_ALIAS="$WORK_ENTRY_ALIAS" WORK_M01_PASS="$WORK_ENTRY_PASS" \
    WORK_PEER_SIGNER_SHA256="$WORK_CORE_SIGNER_SHA256" WORK_M01_VERSION_CODE=1 bash tools/build-work-pair.sh "$1" m01
else
  WORK_CORE_KEYSTORE="$tmp/core.p12" WORK_M01_KEYSTORE="$tmp/m01.p12" WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" \
    WORK_M01_ALIAS="$WORK_ENTRY_ALIAS" WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_M01_PASS="$WORK_ENTRY_PASS" \
    WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=1 bash tools/build-work-pair.sh "$1"
fi
for role in m02 m03; do
  WORK_ENTRY_KEYSTORE="$tmp/$role.p12" WORK_ENTRY_VERSION_CODE=1 bash tools/build-work-entry.sh "$role" "$1"
done
if [[ "${2:-}" == upgrade || "${2:-}" == module-verify ||
      ( "${2:-}" == functional && "${WORK_READONLY_UPDATE_FIXTURE:-false}" == true ) ]]; then
  WORK_M01_KEYSTORE="$tmp/m01.p12" WORK_M01_ALIAS="$WORK_ENTRY_ALIAS" WORK_M01_PASS="$WORK_ENTRY_PASS" \
    WORK_PEER_SIGNER_SHA256="$WORK_CORE_SIGNER_SHA256" WORK_M01_VERSION_CODE=2 bash tools/build-work-pair.sh "$1/upgrade" m01
fi
if [[ "${2:-}" == m03-update ]]; then
  WORK_ENTRY_KEYSTORE="$tmp/m03.p12" WORK_ENTRY_VERSION_CODE=2 \
    bash tools/build-work-entry.sh m03 "$1/upgrade"
fi
if [[ "${2:-}" == injection-input || "${2:-}" == meal-decimal || "${2:-}" == m03-update || "${2:-}" == v1-legacy-fence || "${2:-}" == v1-bound ]]; then
  PROBE_M03_KEY="$tmp/m03.p12" bash tests/work-apk/input-driver/build.sh "$1"
fi
if [[ "${2:-}" == transfer || "${2:-}" == v1-legacy-fence || "${2:-}" == v1-bound ]]; then
  PROBE_CORE_KEY="$tmp/core.p12" bash tests/work-apk/transfer/build-instrument.sh "$1"
fi
if [[ "${2:-}" == inventory ]]; then
  WORK_INSTALL_UI_PROBE=true WORK_RESTORE_UI_PROBE=true WORK_CORE_KEYSTORE="$tmp/core.p12" \
    WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_CORE_VERSION_CODE=1 \
    WORK_PEER_SIGNER_SHA256="$(pin m01)" bash tools/build-work-pair.sh "$1/diagnostic" core
fi
if [[ "${2:-}" == candidate || "${2:-}" == module-verify ]]; then
  export EXPECTED_TEMP_CORE="$WORK_CORE_SIGNER_SHA256" EXPECTED_TEMP_M01="$(pin m01)"
  export EXPECTED_TEMP_M02="$WORK_M02_SIGNER_SHA256" EXPECTED_TEMP_M03="$WORK_M03_SIGNER_SHA256"
  export EXPECTED_TEMP_SOURCE="$(git rev-parse HEAD)"
  python3 - "$1/expected-qa.json" <<'INNER'
import json,os,sys
roles=("core","m01","m02","m03")
with open(sys.argv[1],"x",encoding="utf-8") as f:
    json.dump({"purpose":"qa-local","declaredSourceCommit":os.environ["EXPECTED_TEMP_SOURCE"],
        "components":{r:{"versionCode":1,"certificateSha256":os.environ["EXPECTED_TEMP_"+r.upper()]} for r in roles}},f)
INNER
fi
if [[ "${2:-}" == functional || "${2:-}" == functional-meal-picker || "${2:-}" == functional-module-compat || "${2:-}" == functional-journal-head || "${2:-}" == functional-journal-live ]]; then
  WORK_LEDGER_V2_FUNCTIONAL=true WORK_CORE_KEYSTORE="$tmp/core.p12" WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" \
    WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_CORE_VERSION_CODE=2 WORK_PEER_SIGNER_SHA256="$(pin m01)" \
    bash tools/build-work-pair.sh "$1/functional" core
fi
if [[ "${2:-}" == functional-bound ]]; then
  WORK_LEDGER_V2_FUNCTIONAL=true WORK_FUNCTIONAL_BOUND_QA=true WORK_FUNCTIONAL_BOUND_RESTORE_QA="$functional_restore_q" WORK_FUNCTIONAL_FIRST_RESTORE_QA="$first_restore_q" WORK_CORE_KEYSTORE="$tmp/core.p12" \
    WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_CORE_VERSION_CODE=2 \
    WORK_PEER_SIGNER_SHA256="$(pin m01)" bash tools/build-work-pair.sh "$1/functional-bound" core
  for role in m02 m03; do
    WORK_ENTRY_BOUND_TRIAL=true WORK_ENTRY_KEYSTORE="$tmp/$role.p12" WORK_ENTRY_VERSION_CODE=2 \
      bash tools/build-work-entry.sh "$role" "$1/functional-bound"
  done
  PROBE_M03_KEY="$tmp/m03.p12" PROBE_BOUND_CAPABILITIES="$first_restore_q" bash tests/work-apk/input-driver/build.sh "$1"
  if [[ "$first_restore_q" == true ]]; then
    PROBE_M03_KEY="$tmp/m02.p12" PROBE_BOUND_CAPABILITIES=m02 bash tests/work-apk/input-driver/build.sh "$1"
    PROBE_CORE_KEY="$tmp/core.p12" bash tests/work-apk/transfer/build-instrument.sh "$1/functional-bound" meal-picker
  fi
  WORK_ENTRY_KEYSTORE="$tmp/m02.p12" WORK_ENTRY_VERSION_CODE=3 \
    bash tools/build-work-entry.sh m02 "$1/functional-unbound-control"
fi
if [[ "${2:-}" == functional-journal-head ]]; then
  PROBE_M01_KEY="$tmp/m01.p12" bash tests/work-apk/journal-head-fixture/build.sh "$1"
fi
if [[ "${2:-}" == functional-module-compat ]]; then
  WORK_ENTRY_BOUND_TRIAL=true WORK_ENTRY_KEYSTORE="$tmp/m02.p12" WORK_ENTRY_VERSION_CODE=1 \
    bash tools/build-work-entry.sh m02 "$1/incompatible"
fi
if [[ "${2:-}" == functional-meal-picker || "${2:-}" == functional-journal-live ]]; then
  PROBE_CORE_KEY="$tmp/core.p12" bash tests/work-apk/transfer/build-instrument.sh "$1/functional" meal-picker
fi
if [[ "${2:-}" == core-v2 || "${2:-}" == bound-v2 ]]; then
  WORK_LEDGER_V2_TRIAL=true WORK_CORE_KEYSTORE="$tmp/core.p12" WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" \
    WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_CORE_VERSION_CODE=2 WORK_PEER_SIGNER_SHA256="$(pin m01)" \
    bash tools/build-work-pair.sh "$1/v2" core
fi
if [[ "${2:-}" == bound-v2 ]]; then
  for role in m02 m03; do
    WORK_ENTRY_BOUND_TRIAL=true WORK_ENTRY_KEYSTORE="$tmp/$role.p12" WORK_ENTRY_VERSION_CODE=2 \
      bash tools/build-work-entry.sh "$role" "$1/v2"
  done
fi
if [[ "${2:-}" == v1-bound ]]; then
  WORK_V1_BOUND_PROBE=true WORK_CORE_KEYSTORE="$tmp/core.p12" WORK_CORE_ALIAS="$WORK_ENTRY_ALIAS" \
    WORK_CORE_PASS="$WORK_ENTRY_PASS" WORK_CORE_VERSION_CODE=2 WORK_PEER_SIGNER_SHA256="$(pin m01)" \
    bash tools/build-work-pair.sh "$1/v1bound" core
  for role in m02 m03; do
    WORK_ENTRY_BOUND_TRIAL=true WORK_ENTRY_KEYSTORE="$tmp/$role.p12" WORK_ENTRY_VERSION_CODE=2 \
      bash tools/build-work-entry.sh "$role" "$1/v1bound"
  done
fi
if [[ "${2:-}" == module-verify ]]; then
  WORK_ENTRY_BOUND_TRIAL=true WORK_ENTRY_KEYSTORE="$tmp/m02.p12" WORK_ENTRY_VERSION_CODE=2 \
    bash tools/build-work-entry.sh m02 "$1/bound"
fi
out="$(realpath "$1")"
if [[ "${2:-}" == functional-meal-picker || "${2:-}" == functional-journal-head || "${2:-}" == functional-journal-live ]]; then
  (cd "$out"; sha256sum functional/core.apk m01.apk m02.apk m03.apk > SHA256SUMS)
else
  (cd "$out"; sha256sum core.apk m01.apk m02.apk m03.apk > SHA256SUMS)
fi
