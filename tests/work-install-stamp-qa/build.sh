#!/usr/bin/env bash
# Build only disposable trial CORE and three M01 identities; never changes the tracked manifest.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?output folder}" "${JAVA_HOME:?JDK required}" "${ANDROID_SDK_ROOT:?SDK required}"
mkdir -p "$1"; out="$(realpath "$1")"
t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
export WORK_CORE_PASS=temporary-installed-stamp-core WORK_M01_PASS=temporary-installed-stamp-m01
export WORK_CORE_KEYSTORE="$t/core.p12" WORK_M01_KEYSTORE="$t/m01.p12"
export WORK_CORE_ALIAS=stampprobe WORK_M01_ALIAS=stampprobe
export WORK_CORE_VERSION_CODE=1 WORK_M01_VERSION_CODE=2
for role in CORE M01; do
    key=WORK_${role}_KEYSTORE; pass=WORK_${role}_PASS
    "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore "${!key}" \
        -storepass:env "$pass" -alias stampprobe -dname "CN=Disposable $role installed stamp" -validity 2 >/dev/null
done
env -u WORK_RESTORE_UI_PROBE -u WORK_UPDATE_UI_PROBE -u WORK_LEDGER_V2_TRIAL \
    -u WORK_ENTRY_BOUND_TRIAL -u WORK_V1_BOUND_PROBE WORK_INSTALL_UI_PROBE=true \
    bash tools/build-work-pair.sh "$out"
cert(){ "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
export WORK_PEER_SIGNER_SHA256="$(cert "$out/core.apk")" WORK_M01_VERSION_CODE=3
bash tools/build-work-pair.sh "$out/verified" m01

# Same builder, keys, code, version and signed API metadata; only an inert launcher label differs.
scratch="$t/comparator"
mkdir -p "$scratch/tools" "$scratch/modules/m01" "$scratch/tests/work-apk"
cp tools/build-work-pair.sh "$scratch/tools/"
cp tests/work-apk/check.py "$scratch/tests/work-apk/"
cp -R modules/m01/working "$scratch/modules/m01/"
python3 - "$scratch/modules/m01/working/AndroidManifest.xml" <<'PY'
from pathlib import Path
import re,sys
p=Path(sys.argv[1])
s,count=re.subn(r'(<application\b[^>]*\bandroid:label=)"[^"]+"',r'\1"Journal comparator"',p.read_text(encoding="utf-8"),count=1)
assert count==1,"exact comparator label change"
p.write_text(s,encoding="utf-8")
PY
bash "$scratch/tools/build-work-pair.sh" "$out/external" m01

package(){ "$tools/aapt2" dump badging "$1" | sed -n 's/^package: \(name=.* versionCode=.* versionName=.*\)$/\1/p'; }
chosen="$(package "$out/verified/m01.apk")"
[[ "$chosen" == "name='org.glukopapa.v4.lite.m01' versionCode='3' versionName='0.1.3'"* ]]
[[ "$chosen" == "$(package "$out/external/m01.apk")" ]]
[[ "$(package "$out/m01.apk")" == "name='org.glukopapa.v4.lite.m01' versionCode='2'"* ]]
pin="$(cert "$out/m01.apk")"
[[ "$pin" =~ ^[0-9a-f]{64}$ && "$pin" == "$(cert "$out/verified/m01.apk")" && "$pin" == "$(cert "$out/external/m01.apk")" && "$pin" != "$WORK_PEER_SIGNER_SHA256" ]]
manifest_without_label(){
    "$tools/aapt2" dump xmltree --file AndroidManifest.xml "$1" | sed '/android:label(/d'
}
diff -u <(manifest_without_label "$out/verified/m01.apk") <(manifest_without_label "$out/external/m01.apk")
chosen_hash="$(sha256sum "$out/verified/m01.apk" | cut -d ' ' -f1)"
external_hash="$(sha256sum "$out/external/m01.apk" | cut -d ' ' -f1)"
[[ "$chosen_hash" != "$external_hash" ]]
echo 'PASS M01 v2 and two exactly distinct signed M01 v3 with same identity, pinned signer and contract metadata'
