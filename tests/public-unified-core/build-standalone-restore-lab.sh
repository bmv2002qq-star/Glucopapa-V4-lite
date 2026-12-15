#!/usr/bin/env bash
# Standalone journal restoration product-shaped TEST APK; real owner signing is unavailable here.
set -euo pipefail
out="$(realpath -e "$1")"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT
mkdir "$stage/tree"
git archive HEAD | tar -x -C "$stage/tree"
install -m 644 tests/public-unified-core/StandaloneFirstRestoreProbeActivity.java \
  "$stage/tree/core/working/app/org/glukopapa/v4/lite/working/"
cd "$stage/tree"
python3 - <<'PY'
from pathlib import Path
p=Path("tools/build-work-pair.sh")
s=p.read_text()
def one(anchor, replacement):
    global s
    if s.count(anchor)!=1:
        raise SystemExit("Fixture build source anchor changed")
    s=s.replace(anchor,replacement)
one('    core_assets="$t/functional-v2-assets"',
    '    sed -i -e \'s/<application /<application android:testOnly="true" /\' '
    '-e \'/<\\/application>/i\\        <activity android:name="org.glukopapa.v4.lite.working.StandaloneFirstRestoreProbeActivity" android:exported="false"/>\' "$core_manifest"\n'
    '    core_assets="$t/functional-v2-assets"')
one('    if [[ "$functional_restore_qa" == true || "$personal_recovery" == true ]]; then\n      trial_sources+=(',
    '    trial_sources+=(core/working/correction/org/glukopapa/v4/lite/working/WorkingCorrection{Archive,Restore}.java\n'
    '      core/working/correction/org/glukopapa/v4/lite/working/WorkingV2FilesActivity.java\n'
    '      core/working/java/org/glukopapa/v4/lite/working/ProtectedOriginalFile.java)\n'
    '    if [[ "$functional_restore_qa" == true || "$personal_recovery" == true ]]; then\n      trial_sources+=(')
one('final class WorkLedgerMode {\n    static final boolean V2=true;\n    static final boolean FILES=false;',
    'final class WorkLedgerMode {\n    static final boolean V2=true;\n    static final boolean FILES=true;')
one('    static void openFiles(android.app.Activity a){}\n    static void openExport(android.app.Activity a){',
    '    static void openFiles(android.app.Activity a){\n'
    '        if(canStart(a) && new WorkingOwnerState(a).firstRestoreAccessUnused())\n'
    '            a.startActivity(new android.content.Intent(a,StandaloneFirstRestoreProbeActivity.class));\n'
    '    }\n    static void openExport(android.app.Activity a){')
one('  python3 tests/work-apk/check.py "$1" "$t/$1.apk" --signer "$5" --build-tools "$tools" "${qa_gate[@]}"',
    '  "$tools/apksigner" verify --min-sdk-version 36 --max-sdk-version 36 --print-certs "$t/$1.apk" > "$t/gp170-signature.log"\n'
    '  grep -Fx "Signer #1 certificate SHA-256 digest: $5" "$t/gp170-signature.log"')
p.write_text(s)
PY
bash -n tools/build-work-pair.sh
export WORK_CORE_KEYSTORE="$stage/synthetic.p12"
export WORK_CORE_ALIAS=synthetic-standalone-restore
export WORK_CORE_PASS="$(openssl rand -hex 24)"
echo "::add-mask::$WORK_CORE_PASS"
keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$WORK_CORE_KEYSTORE" \
  -storepass:env WORK_CORE_PASS -keypass:env WORK_CORE_PASS -alias "$WORK_CORE_ALIAS" \
  -keyalg RSA -keysize 2048 -dname 'CN=Disposable V4 Restore Test' -validity 2
export WORK_LEDGER_V2_FUNCTIONAL=true WORK_CORE_VERSION_CODE=1018
WORK_PEER_SIGNER_SHA256="$(printf '0%.0s' {1..64})"; export WORK_PEER_SIGNER_SHA256
bash tools/build-work-pair.sh "$stage/fixture" core
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
"$bt/aapt2" dump xmltree "$stage/fixture/core.apk" --file AndroidManifest.xml > "$stage/test.xml"
"$bt/aapt2" dump xmltree "$out/candidate.apk" --file AndroidManifest.xml > "$stage/ordinary.xml"
grep -E 'android:testOnly.*(true|0xffffffff|0x1)$' "$stage/test.xml"
grep -A 1 'StandaloneFirstRestoreProbeActivity' "$stage/test.xml" | grep -E 'android:exported.*(false|0x0)$'
if grep -E 'android:testOnly|StandaloneFirstRestoreProbeActivity|WorkFunctionalBoundRestoreHost|PersonalRecoveryRestoreActivity' "$stage/ordinary.xml"; then exit 1; fi
python3 - "$stage/fixture/core.apk" "$out/candidate.apk" <<'PY'
import sys, zipfile
def dex(path):
    with zipfile.ZipFile(path) as z:
        return b"".join(z.read(n) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex"))
host=b"StandaloneFirstRestoreProbeActivity"
writer=b"WorkingCorrectionRestore;"
assert host in dex(sys.argv[1]) and writer in dex(sys.argv[1])
assert host not in dex(sys.argv[2]) and writer not in dex(sys.argv[2])
PY
install -m 600 "$stage/fixture/core.apk" "$out/standalone-restore-test.apk"
