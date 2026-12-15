#!/usr/bin/env bash
# Synthetic upgrade test only. Inputs are the public historical source tree and empty temporary output.
set -euo pipefail
old="$(realpath "$1")"
test "$(git -C "$old" rev-parse HEAD)" = 9ff99edbb91dc12bf8f29cb5a664bfd0c11e57e1
test ! -e "$2"
mkdir -m 700 "$2"
out="$(realpath "$2")"
d="$(mktemp -d)"; trap 'rm -rf "$d"' EXIT
export TEST_UPGRADE_PASSWORD="$(openssl rand -hex 24)"
echo "::add-mask::$TEST_UPGRADE_PASSWORD"
k="$JAVA_HOME/bin/keytool"
for role in core journal; do
  "$k" -genkeypair -noprompt -keyalg RSA -keysize 2048 -keystore "$d/$role.p12" -storetype PKCS12 \
    -storepass:env TEST_UPGRADE_PASSWORD -keypass:env TEST_UPGRADE_PASSWORD -alias synthetic -dname "CN=Synthetic $role upgrade test" -validity 3 >/dev/null 2>&1
done
signer() { "$k" -exportcert -keystore "$d/$1.p12" -storepass:env TEST_UPGRADE_PASSWORD -alias synthetic | sha256sum | cut -d' ' -f1; }
core="$(signer core)"; journal="$(signer journal)"
test "$core" != "$journal"
install -m 644 tests/public-unified-core/Gp70HistoricalSeed.java "$old/core/working/app/org/glukopapa/v4/lite/working/"
python3 - "$old" <<'PYOLD'
import pathlib, sys
root=pathlib.Path(sys.argv[1])
def replace(file, anchor, patch):
    p=root/file
    s=p.read_text()
    if s.count(anchor)!=1: raise SystemExit("Historical fixture anchor changed")
    p.write_text(s.replace(anchor, patch))
anchor='        button(panel,"Подробности записей",()->{'
replace("core/working/app/org/glukopapa/v4/lite/working/WorkCoreActivity.java", anchor,
        '        if(Gp70HistoricalSeed.allowed(this))button(panel,"GP70 synthetic seed",()->{\n'
        '            status.setText(Gp70HistoricalSeed.seed(this)?"GP70_SEED_READY":"GP70_SEED_REFUSED");\n'
        '        });\n'+anchor)
PYOLD
(
  cd "$old"
  WORK_M01_KEYSTORE="$d/journal.p12" WORK_M01_ALIAS=synthetic WORK_M01_PASS="$TEST_UPGRADE_PASSWORD" \
    WORK_M01_VERSION_CODE=1002 WORK_PEER_SIGNER_SHA256="$core" bash tools/build-work-pair.sh "$d/old-journal" m01
  WORK_LEDGER_V2_FUNCTIONAL=true WORK_FUNCTIONAL_BOUND_QA=true WORK_PEER_SIGNER_SHA256="$journal" \
    WORK_CORE_KEYSTORE="$d/core.p12" WORK_CORE_ALIAS=synthetic WORK_CORE_PASS="$TEST_UPGRADE_PASSWORD" \
    WORK_CORE_VERSION_CODE=1002 bash tools/build-work-pair.sh "$d/old-core" core
)
zero="$(printf '0%.0s' {1..64})"
WORK_LEDGER_V2_FUNCTIONAL=true WORK_PEER_SIGNER_SHA256="$zero" \
  WORK_CORE_KEYSTORE="$d/core.p12" WORK_CORE_ALIAS=synthetic WORK_CORE_PASS="$TEST_UPGRADE_PASSWORD" \
  WORK_CORE_VERSION_CODE=1017 bash tools/build-work-pair.sh "$d/new-core" core
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
"$bt/aapt2" dump xmltree "$d/old-core/core.apk" --file AndroidManifest.xml > "$d/old.xml"
grep -q 'android:testOnly' "$d/old.xml"
"$bt/aapt2" dump xmltree "$d/new-core/core.apk" --file AndroidManifest.xml > "$d/new.xml"
if grep -E 'android:(testOnly|debuggable)' "$d/new.xml"; then exit 1; fi
for apk in "$d/old-core/core.apk" "$d/new-core/core.apk"; do
  "$bt/apksigner" verify --min-sdk-version 36 --max-sdk-version 36 --print-certs "$apk" > "$d/verify.log"
  grep -F "Signer #1 certificate SHA-256 digest: $core" "$d/verify.log"
done
install -m 600 "$d/old-core/core.apk" "$out/seeded-1002.apk"
install -m 600 "$d/old-journal/m01.apk" "$out/baseline-m01.apk"
install -m 600 "$d/new-core/core.apk" "$out/candidate.apk"
python3 - "$out" <<'PY'
import hashlib,json,pathlib,sys,zipfile
out=pathlib.Path(sys.argv[1]); candidate=out/"candidate.apk"
with zipfile.ZipFile(candidate) as z:
    assert not any(n.endswith((".pem",".jks",".p12",".gpmodule")) for n in z.namelist())
    assert not any(b"Gp70HistoricalSeed" in z.read(n) or b"GP70_SEED_READY" in z.read(n)
                   for n in z.namelist() if n.startswith("classes") and n.endswith(".dex"))
receipt=dict(package="org.glukopapa.v4.lite.core",oldVersion=1002,candidateVersion=1017,
             candidateSha256=hashlib.sha256(candidate.read_bytes()).hexdigest())
(out/"receipt.json").write_text(json.dumps(receipt))
PY
