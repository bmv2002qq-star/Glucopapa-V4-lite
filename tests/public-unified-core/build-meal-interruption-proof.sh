#!/usr/bin/env bash
# Disposable emulator scenario only; patch a scratch copy, never the ordinary source or build.
set -euo pipefail
out="$1"; test ! -e "$out"; mkdir -m 700 "$out"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/tree"; git archive HEAD | tar -x -C "$tmp/tree"
cd "$tmp/tree"
python3 - <<'PY'
from pathlib import Path
def one(s,a,b):
    if s.count(a)!=1: raise SystemExit("Exact fault fixture anchor missing")
    return s.replace(a,b)
p=Path("core/working/app/org/glukopapa/v4/lite/working/CoreLocalMealActivity.java")
s=p.read_text()
s=one(s,'                                new ConfirmedFactWriter(ledger).confirmMeal(scope,a.id(),a.at(),a.confirmed(),a.meal());',
'''                                if(!retrying && "LAB177Before".equals(a.food()))interruptFixture();
                                var receipt=new ConfirmedFactWriter(ledger).confirmMeal(scope,a.id(),a.at(),a.confirmed(),a.meal());
                                if(!retrying && "LAB177After".equals(a.food())
                                    && receipt.status()==CoreFactLedger.Status.COMMITTED)interruptFixture();''')
s=one(s,"    private void newEntry(){",'''    private void interruptFixture(){
        if(android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE)
            && (getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_TEST_ONLY)!=0)
            android.os.Process.killProcess(android.os.Process.myPid());
    }

    private void newEntry(){''')
p.write_text(s)
p=Path("tools/build-work-pair.sh");s=p.read_text()
s=one(s,'    core_assets="$t/functional-v2-assets"',
      '    sed -i \'s/<application /<application android:testOnly="true" /\' "$core_manifest"\n'
      '    core_assets="$t/functional-v2-assets"')
s=one(s,'  python3 tests/work-apk/check.py "$1" "$t/$1.apk" --signer "$5" --build-tools "$tools" "${qa_gate[@]}"',
      '  "$tools/apksigner" verify --min-sdk-version 36 --max-sdk-version 36 --print-certs "$t/$1.apk" > "$t/fault-signature.log"\n'
      '  grep -Fx "Signer #1 certificate SHA-256 digest: $5" "$t/fault-signature.log"')
p.write_text(s)
PY
bash -n tools/build-work-pair.sh
export WORK_CORE_KEYSTORE="$tmp/fixture.p12" WORK_CORE_ALIAS=temporary-meal-recovery
export WORK_CORE_PASS="$(openssl rand -hex 24)"; echo "::add-mask::$WORK_CORE_PASS"
keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$WORK_CORE_KEYSTORE" -alias "$WORK_CORE_ALIAS" \
  -storepass:env WORK_CORE_PASS -keypass:env WORK_CORE_PASS -keyalg RSA -keysize 2048 \
  -dname 'CN=Disposable Meal Recovery Fixture' -validity 2 >/dev/null 2>&1
export WORK_LEDGER_V2_FUNCTIONAL=true WORK_CORE_VERSION_CODE=1021
WORK_PEER_SIGNER_SHA256="$(printf '0%.0s' {1..64})"; export WORK_PEER_SIGNER_SHA256
bash tools/build-work-pair.sh "$tmp/output" core
bt="$ANDROID_SDK_ROOT/build-tools/34.0.0"
"$bt/aapt2" dump xmltree "$tmp/output/core.apk" --file AndroidManifest.xml > "$tmp/info.xml"
grep -E 'android:testOnly.*(true|0xffffffff|0x1)$' "$tmp/info.xml"
grep -A 1 'CoreLocalMealActivity' "$tmp/info.xml" | grep -E 'android:exported.*(false|0x0)$'
install -m 600 "$tmp/output/core.apk" "$out/core.apk"
