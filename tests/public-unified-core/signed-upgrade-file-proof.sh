#!/usr/bin/env bash
set -euo pipefail
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
export LAB_UPGRADE_FILE_PASS="$(openssl rand -hex 24)"
echo "::add-mask::$LAB_UPGRADE_FILE_PASS"
for role in baseline foreign; do
  keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$tmp/$role.p12" -alias v4review \
    -storepass:env LAB_UPGRADE_FILE_PASS -keypass:env LAB_UPGRADE_FILE_PASS -keyalg RSA -keysize 2048 \
    -dname "CN=Disposable $role File Test" -validity 2 >/dev/null 2>&1
done
cert() {
  keytool -exportcert -keystore "$tmp/$1.p12" -storepass:env LAB_UPGRADE_FILE_PASS -alias v4review | sha256sum | cut -d' ' -f1
}
pin="$(cert baseline)"; foreign="$(cert foreign)"
# This freshly generated baseline with version 1002 is not a personal historical artifact.
(
  export WORK_LEDGER_V2_FUNCTIONAL=true WORK_CORE_VERSION_CODE=1002
  export WORK_CORE_KEYSTORE="$tmp/baseline.p12" WORK_CORE_ALIAS=v4review WORK_CORE_PASS="$LAB_UPGRADE_FILE_PASS"
  WORK_PEER_SIGNER_SHA256="$(printf '0%.0s' {1..64})"; export WORK_PEER_SIGNER_SHA256
  bash tools/build-work-pair.sh "$tmp/old" core
)
WORK_LEDGER_V2_FUNCTIONAL=true WORK_UNSIGNED_CORE=true WORK_CORE_VERSION_CODE=1023 \
  WORK_STANDALONE_RESTORE_CORE_CERT_SHA256="$pin" bash tools/build-work-pair.sh "$tmp/unsigned" core
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
new_unsigned="$tmp/unsigned/core-unsigned.apk"
old="$tmp/old/core.apk"
new="$tmp/candidate.apk"
"$bt/apksigner" sign --ks "$tmp/baseline.p12" --ks-key-alias v4review --ks-pass env:LAB_UPGRADE_FILE_PASS \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
  --out "$new" "$new_unsigned"
hash() { sha256sum "$1" | cut -d' ' -f1; }
common=(--aapt2 "$bt/aapt2" --apksigner "$bt/apksigner" --unsigned "$new_unsigned"
  --unsigned-sha256 "$(hash "$new_unsigned")" --candidate "$new" --candidate-version 1023 --require-restore)
call() { python3 tools/verify-signed-core-upgrade.py "${common[@]}" "$@"; }
expect_refusal() {
  reason="$1"; shift
  if call "$@" > "$tmp/refused.log" 2>&1; then echo "Unexpected upgrade preflight acceptance" >&2; exit 1; fi
  grep -Fx "$reason" "$tmp/refused.log"
}
call --baseline "$old" --baseline-sha256 "$(hash "$old")" --baseline-version 1002 --approved-cert "$pin"
expect_refusal 'Baseline SHA-256 differs from the independently approved installed APK' \
    --baseline "$old" --baseline-sha256 "$(printf '1%.0s' {1..64})" --baseline-version 1002 --approved-cert "$pin"
expect_refusal 'Baseline certificate differs from the independently approved current signer' \
    --baseline "$old" --baseline-sha256 "$(hash "$old")" --baseline-version 1002 --approved-cert "$foreign"
expect_refusal 'Candidate version must be strictly greater than the installed version' \
    --baseline "$new" --baseline-sha256 "$(hash "$new")" --baseline-version 1023 --approved-cert "$pin"
printf 'GP179 OFFLINE SIGNED CORE TRANSITION FIXTURE PASS 4/4\n'
