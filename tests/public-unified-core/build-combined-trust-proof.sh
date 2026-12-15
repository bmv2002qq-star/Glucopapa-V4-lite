#!/usr/bin/env bash
set -euo pipefail
out="$1"
test ! -e "$out"
mkdir -m 700 "$out"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
export COMBINED_FIXTURE_PASS="$(openssl rand -hex 24)"
echo "::add-mask::$COMBINED_FIXTURE_PASS"
keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$tmp/fixture.p12" -alias fixture \
  -storepass:env COMBINED_FIXTURE_PASS -keypass:env COMBINED_FIXTURE_PASS -keyalg RSA -keysize 2048 \
  -dname 'CN=Disposable Unit Integration' -validity 2 > /dev/null 2>&1
export WORK_STANDALONE_RESTORE_CORE_CERT_SHA256="$(keytool -exportcert -keystore "$tmp/fixture.p12" \
  -alias fixture -storepass:env COMBINED_FIXTURE_PASS | sha256sum | cut -d' ' -f1)"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$tmp/module.pem" 2>/dev/null
openssl pkey -in "$tmp/module.pem" -pubout -outform DER -out "$tmp/module.der"
export WORK_PLAN_SUMMARY_SPKI_DER="$tmp/module.der"
export WORK_PLAN_SUMMARY_SPKI_SHA256="$(sha256sum "$tmp/module.der" | cut -d' ' -f1)"
export WORK_UNSIGNED_CORE=true WORK_LEDGER_V2_FUNCTIONAL=true WORK_CORE_VERSION_CODE=1020
# Fictional pins test fail-closed behavior. No xDrip APK or medical input is loaded in this job.
export WORK_XDRIP_SIGNER_SHA256="$(printf '1%.0s' {1..64})" WORK_XDRIP_VERSION_CODE=310
export WORK_XDRIP_VERSION_NAME=Synthetic.Config.Only
if bash tools/build-work-pair.sh "$tmp/refused" core > "$tmp/refused.log" 2>&1; then exit 1; fi
grep -F 'Keyless xDrip admission requires the exact signer, version code, version name and APK SHA-256.' "$tmp/refused.log"
test ! -e "$tmp/refused/core-unsigned.apk"
export WORK_XDRIP_APK_SHA256="$(printf '2%.0s' {1..64})"
bash tools/build-work-pair.sh "$tmp/keyless" core
base="$tmp/keyless/core-unsigned.apk"
hash="$(sha256sum "$base" | cut -d' ' -f1)"
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
"$bt/apksigner" sign --ks "$tmp/fixture.p12" --ks-key-alias fixture --ks-pass env:COMBINED_FIXTURE_PASS \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
  --out "$out/combined.apk" "$base"
python3 tools/verify-signed-core-payload.py "$bt/apksigner" "$base" "$out/combined.apk" "$hash" "$WORK_STANDALONE_RESTORE_CORE_CERT_SHA256"
"$bt/aapt2" dump xmltree "$out/combined.apk" --file AndroidManifest.xml > "$tmp/info.xml"
if grep -E 'android:testOnly|android:debuggable' "$tmp/info.xml"; then exit 1; fi
python3 - "$out/combined.apk" <<'PY'
import hashlib,os,sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    pins=[n for n in z.namelist() if n.endswith((".pem",".p12",".jks",".der",".gpmodule"))]
    assert pins==["assets/plan-summary-owner.der"]
    assert hashlib.sha256(z.read(pins[0])).hexdigest()==os.environ["WORK_PLAN_SUMMARY_SPKI_SHA256"]
    dex=b"".join(z.read(n) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex"))
    for name in ("WORK_XDRIP_SIGNER_SHA256","WORK_XDRIP_APK_SHA256","WORK_XDRIP_VERSION_NAME"):
        assert os.environ[name].encode() in dex
PY
