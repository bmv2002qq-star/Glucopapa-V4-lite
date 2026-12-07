#!/usr/bin/env bash
# Disposable build; no permanent keys, no APK retention in CI, unchanged working apps.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${1:?Output directory}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
mkdir -p -- "$1"
out="$(realpath -- "$1")"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
platform="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
export QA_RESEARCH_PASSWORD=temporary-research-isolation-proof
for file in core m01 m04 m05 m06; do test ! -e "$out/$file.apk"; done
env -u WORK_INSTALL_UI_PROBE -u WORK_RESTORE_UI_PROBE -u WORK_UPDATE_UI_PROBE \
    -u WORK_LEDGER_V2_TRIAL -u WORK_ENTRY_BOUND_TRIAL -u WORK_V1_BOUND_PROBE \
    bash tests/work-apk/build-probe.sh "$out"
for role in m04 m05 m06; do
  app="org.glukopapa.v4.lite.g0.$role"
  part="$temp/$role"
  mkdir -p "$part/classes" "$part/dex"
  python3 - "$role" "$app" "$part/AndroidManifest.xml" <<'PY'
import pathlib
import sys
import xml.etree.ElementTree as xml
role, package, output = sys.argv[1:]
ns = "http://schemas.android.com/apk/res/android"
xml.register_namespace("android", ns)
a = lambda name: "{"+ns+"}"+name
base = pathlib.Path("modules") / role / "src"
manifest = xml.parse(base / "main/AndroidManifest.xml").getroot()
manifest.set("package", package)
app = manifest.find("application")
assert app is not None
app.set(a("testOnly"), "true")
manifest.insert(0, xml.Element("uses-sdk", {a("minSdkVersion"): "34", a("targetSdkVersion"): "35"}))
queries = manifest.find("queries")
assert queries is not None
xml.SubElement(queries, "provider", {a("authorities"): "org.glukopapa.v4.lite.core.journal"})
if role != "m06":
    debug = xml.parse(base / "debug/AndroidManifest.xml").getroot()
    for entry in debug.findall("uses-permission"):
        manifest.insert(1, entry)
    for entry in debug.findall("application/activity"):
        app.append(entry)
xml.SubElement(manifest, "instrumentation", {
    a("name"): "org.glukopapa.v4.lite.qa.research.IsolationProbe", a("targetPackage"): package})
xml.ElementTree(manifest).write(output, encoding="utf-8", xml_declaration=True)
PY
  src=("modules/$role/src/main/java/org/glukopapa/v4/lite/g0/$role/MainActivity.java"
       contracts/src/main/java/org/glukopapa/v4/lite/contract/*.java
       tests/work-research-isolation-qa/IsolationProbe.java)
  if [[ "$role" != m06 ]]; then
    src+=(modules/shared/research/android/org/glukopapa/v4/lite/research/InputInventoryActivity.java)
  fi
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$platform" -d "$part/classes" "${src[@]}"
  "$JAVA_HOME/bin/jar" cf "$part/probe.jar" -C "$part/classes" .
  "$tools/d8" --release --min-api 34 --lib "$platform" --output "$part/dex" "$part/probe.jar"
  "$tools/aapt2" link -I "$platform" --manifest "$part/AndroidManifest.xml" --version-code 1 \
    --version-name '0.0.1-g0-isolation-qa' -o "$part/unsigned.apk"
  (cd "$part/dex"; zip -q "$part/unsigned.apk" classes*.dex)
  "$tools/zipalign" -f 4 "$part/unsigned.apk" "$part/aligned.apk"
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -storetype PKCS12 \
    -keystore "$part/key.p12" -storepass:env QA_RESEARCH_PASSWORD -alias research-qa \
    -dname "CN=Disposable coexistence $role" -validity 2 >/dev/null
  "$tools/apksigner" sign --ks "$part/key.p12" --ks-key-alias research-qa \
    --ks-pass env:QA_RESEARCH_PASSWORD --out "$out/$role.apk" "$part/aligned.apk"
  "$tools/apksigner" verify "$out/$role.apk"
done

# Check distinct signers and precise gating, with built APKs only.
for role in core m01 m04 m05 m06; do
  cert="$("$tools/apksigner" verify --print-certs "$out/$role.apk" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')"
  [[ "$cert" =~ ^[0-9a-f]{64}$ ]]
  printf '%s\n' "$cert" >> "$temp/signers"
  "$tools/aapt2" dump xmltree --file AndroidManifest.xml "$out/$role.apk" > "$temp/$role.manifest"
  if [[ "$role" == m0[456] ]]; then
    grep -Eq 'testOnly\([^)]*\)=true' "$temp/$role.manifest"
    grep -Fq 'org.glukopapa.v4.lite.core.journal' "$temp/$role.manifest"
    grep -Fq 'org.glukopapa.v4.lite.qa.research.IsolationProbe' "$temp/$role.manifest"
    if grep -Eq 'android.permission.INTERNET|usesCleartextTraffic' "$temp/$role.manifest"; then exit 1; fi
    if [[ "$role" != m06 ]]; then
      grep -Fq 'org.glukopapa.v4.lite.research.InputInventoryActivity' "$temp/$role.manifest"
    else
      if grep -Fq 'org.glukopapa.v4.lite.research.InputInventoryActivity' "$temp/$role.manifest"; then exit 1; fi
    fi
  else
    if grep -Fq 'org.glukopapa.v4.lite.qa.research.IsolationProbe' "$temp/$role.manifest"; then exit 1; fi
  fi
done
[[ "$(sort -u "$temp/signers" | wc -l)" == 5 ]]
echo 'PASS five SDK-built APKs: distinct signers, research-only probes and explicit WORK authority visibility'
