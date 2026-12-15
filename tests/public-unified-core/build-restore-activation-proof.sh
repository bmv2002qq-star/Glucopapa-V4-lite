#!/usr/bin/env bash
set -euo pipefail
out="$1"
test ! -e "$out"
mkdir -m 700 "$out"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
export FIXTURE_CERT_PASS="$(openssl rand -hex 24)"
echo "::add-mask::$FIXTURE_CERT_PASS"
for role in expected other; do
  keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$tmp/$role.p12" -alias synthetic \
    -storepass:env FIXTURE_CERT_PASS -keypass:env FIXTURE_CERT_PASS -keyalg RSA -keysize 2048 \
    -dname "CN=Disposable $role activation test" -validity 2 > /dev/null 2>&1
done
pin="$(keytool -exportcert -keystore "$tmp/expected.p12" -storepass:env FIXTURE_CERT_PASS -alias synthetic | sha256sum | cut -d ' ' -f 1)"
export WORK_UNSIGNED_CORE=true WORK_LEDGER_V2_FUNCTIONAL=true WORK_CORE_VERSION_CODE=1019
bash tools/build-work-pair.sh "$tmp/default" core
for bad in "" "$(printf '0%.0s' {1..64})" invalid; do
  if WORK_STANDALONE_RESTORE_CORE_CERT_SHA256="$bad" bash tools/build-work-pair.sh "$tmp/rejected" core > "$tmp/rejected.log" 2>&1; then
    exit 1
  fi
  grep -F 'Standalone first restore requires a nonzero certificate' "$tmp/rejected.log"
  test ! -e "$tmp/rejected/core-unsigned.apk"
done
WORK_STANDALONE_RESTORE_CORE_CERT_SHA256="$pin" bash tools/build-work-pair.sh "$tmp/pinned" core
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
for mode in default pinned; do
  "$bt/aapt2" dump xmltree "$tmp/$mode/core-unsigned.apk" --file AndroidManifest.xml > "$tmp/$mode.xml"
done
if grep -E 'WorkStandaloneOwnerRestoreActivity|standaloneOwnerRestore' "$tmp/default.xml"; then exit 1; fi
if grep -E 'android:testOnly|android:debuggable' "$tmp/pinned.xml"; then exit 1; fi
grep -F "sha256:$pin" "$tmp/pinned.xml"
grep -A 1 'WorkStandaloneOwnerRestoreActivity' "$tmp/pinned.xml" | grep -E 'android:exported.*(false|0x0)$'
base="$tmp/pinned/core-unsigned.apk"
input="$(sha256sum "$base" | cut -d ' ' -f1)"
for role in expected other; do
  "$bt/apksigner" sign --ks "$tmp/$role.p12" --ks-key-alias synthetic --ks-pass env:FIXTURE_CERT_PASS \
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
    --out "$out/$role.apk" "$base"
done
python3 tools/verify-signed-core-payload.py "$bt/apksigner" "$base" "$out/expected.apk" "$input" "$pin"
if python3 tools/verify-signed-core-payload.py "$bt/apksigner" "$base" "$out/other.apk" "$input" "$pin" > "$tmp/other.log" 2>&1; then exit 1; fi
grep -F 'Signer does not match the approved certificate' "$tmp/other.log"
python3 - "$tmp/default/core-unsigned.apk" "$base" <<'PY'
import zipfile, sys
def dex(path):
    with zipfile.ZipFile(path) as z:
        return b"".join(z.read(n) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex"))
host=b"WorkStandaloneOwnerRestoreActivity"
writer=b"WorkingCorrectionRestore;"
assert host not in dex(sys.argv[1]) and writer not in dex(sys.argv[1])
assert host in dex(sys.argv[2]) and writer in dex(sys.argv[2])
PY
