#!/usr/bin/env bash
# Public emulator only, no owner certificate or key. The APK is not delivered.
set -euo pipefail
out="$(realpath -e "$1")"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
export ACTIVATION_FIXTURE_PASS="$(openssl rand -hex 24)"
echo "::add-mask::$ACTIVATION_FIXTURE_PASS"
keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$tmp/fixture.p12" -alias fixture \
  -storepass:env ACTIVATION_FIXTURE_PASS -keypass:env ACTIVATION_FIXTURE_PASS -keysize 2048 -keyalg RSA \
  -dname 'CN=Disposable Native Restore Admission Test' -validity 2 > /dev/null 2>&1
pin="$(keytool -exportcert -keystore "$tmp/fixture.p12" -storepass:env ACTIVATION_FIXTURE_PASS -alias fixture | sha256sum | cut -d ' ' -f 1)"
WORK_UNSIGNED_CORE=true WORK_LEDGER_V2_FUNCTIONAL=true WORK_CORE_VERSION_CODE=1019 \
  WORK_STANDALONE_RESTORE_CORE_CERT_SHA256="$pin" bash tools/build-work-pair.sh "$tmp/keyless" core
base="$tmp/keyless/core-unsigned.apk"
hash="$(sha256sum "$base" | cut -d ' ' -f1)"
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
"$bt/apksigner" sign --ks "$tmp/fixture.p12" --ks-key-alias fixture --ks-pass env:ACTIVATION_FIXTURE_PASS \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
  --out "$out/pinned-restore.apk" "$base"
python3 tools/verify-signed-core-payload.py "$bt/apksigner" "$base" "$out/pinned-restore.apk" "$hash" "$pin"
"$bt/aapt2" dump xmltree "$out/pinned-restore.apk" --file AndroidManifest.xml > "$tmp/installed.xml"
if grep -E 'android:testOnly|android:debuggable' "$tmp/installed.xml"; then exit 1; fi
grep -F "sha256:$pin" "$tmp/installed.xml"
