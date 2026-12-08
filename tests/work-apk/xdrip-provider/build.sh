#!/usr/bin/env bash
# Does not access, redistribute, or install the real xDrip application.
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${1:?out}" "${ANDROID_SDK_ROOT:?}" "${JAVA_HOME:?}"
case "${2:-pair}" in
  pair) modes=(trusted foreign); manifest=AndroidManifest.xml ;;
  --permission-only) modes=(trusted); manifest=PermissionManifest.xml ;;
  --functional-preview|--near-expiry|--metadata-only|--no-display-row|--legacy-history) modes=(trusted); manifest=AndroidManifest.xml ;;
  *) echo "Expected --permission-only, --functional-preview, --near-expiry, --metadata-only --no-display-row or no option" >&2; exit 2 ;;
esac
mkdir -p "$1"; out="$(realpath "$1")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
t="$ANDROID_SDK_ROOT/build-tools/34.0.0"
api="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
src=tests/work-apk/xdrip-provider
mkdir -p "$tmp/classes" "$tmp/dex"
provider="$src/DisplayProvider.java"
if [[ "${2:-}" == --no-display-row ]]; then
  # Compile a separate disposable simulator that logs the read but returns no row.
  sed '/        var row=new MatrixCursor/,/        return row;/c\        return null;' "$provider" >"$tmp/DisplayProvider.java"
  grep -q 'Log.i("GP4_SIM_READ"' "$tmp/DisplayProvider.java"
  ! grep -q 'var row=new MatrixCursor' "$tmp/DisplayProvider.java"
  provider="$tmp/DisplayProvider.java"
fi
if [[ "${2:-}" == --legacy-history ]]; then
  # Share a fixed synthetic timestamp across the native fixture and loopback response.
  stamp="$(date +%s%3N)"
  printf '%s\n' "$stamp" > "$out/v2-history-anchor-ms.txt"
  sed "s/System.currentTimeMillis()-1000L/${stamp}L/" "$provider" > "$tmp/DisplayProvider.java"
  grep -q "${stamp}L" "$tmp/DisplayProvider.java"
  provider="$tmp/DisplayProvider.java"
fi
if [[ "${2:-}" == --near-expiry ]]; then
  # Only the disposable simulator changes its synthetic timestamp.
  sed 's/System.currentTimeMillis()-1000L/System.currentTimeMillis()-590000L/' "$provider" >"$tmp/DisplayProvider.java"
  grep -q 'System.currentTimeMillis()-590000L' "$tmp/DisplayProvider.java"
  provider="$tmp/DisplayProvider.java"
fi
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$api" -d "$tmp/classes" "$provider"
"$JAVA_HOME/bin/jar" cf "$tmp/sim.jar" -C "$tmp/classes" .
"$t/d8" --release --min-api 34 --lib "$api" --output "$tmp/dex" "$tmp/sim.jar"
"$t/aapt2" link -I "$api" --manifest "$src/$manifest" --version-code 1 --version-name 0.1-sim -o "$tmp/unsigned.apk"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes*.dex)
"$t/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
export GP4_TEST_KEY_PASS=discardable-provider-only
for mode in "${modes[@]}"; do
  "$JAVA_HOME/bin/keytool" -genkeypair -keyalg RSA -keysize 2048 -keystore "$tmp/$mode.p12" \
    -storetype PKCS12 -storepass:env GP4_TEST_KEY_PASS -alias synthetic -dname "CN=Disposable display $mode" -validity 1 >/dev/null
  "$t/apksigner" sign --ks "$tmp/$mode.p12" --ks-key-alias synthetic --ks-pass env:GP4_TEST_KEY_PASS \
    --out "$out/sim-$mode.apk" "$tmp/aligned.apk"
  "$t/apksigner" verify "$out/sim-$mode.apk"
done
if [[ "${2:-}" == --metadata-only ]]; then
  env -u WORK_XDRIP_SIGNER_SHA256 -u WORK_XDRIP_VERSION_CODE -u WORK_XDRIP_VERSION_NAME bash tests/work-apk/build-entry-probe.sh "$out" functional
  exit 0
fi
cert() { "$t/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
pin="$(cert "$out/sim-trusted.apk")"
[[ "$pin" =~ ^[0-9a-f]{64}$ ]]
if [[ ${#modes[@]} == 2 ]]; then
  [[ "$pin" != "$(cert "$out/sim-foreign.apk")" ]]
  "$t/aapt2" link -I "$api" --manifest "$src/$manifest" --version-code 1 --version-name 0.1-other -o "$tmp/other-name.apk"
  (cd "$tmp/dex" && zip -q "$tmp/other-name.apk" classes*.dex)
  "$t/zipalign" -f 4 "$tmp/other-name.apk" "$tmp/other-name-aligned.apk"
  "$t/apksigner" sign --ks "$tmp/trusted.p12" --ks-key-alias synthetic --ks-pass env:GP4_TEST_KEY_PASS \
    --out "$out/sim-other-name.apk" "$tmp/other-name-aligned.apk"
  [[ "$pin" == "$(cert "$out/sim-other-name.apk")" ]]
fi
if [[ "${2:-}" == --legacy-history ]]; then
  checksum="$(sha256sum "$out/sim-trusted.apk" | cut -d ' ' -f1)"
  WORK_XDRIP_APK_SHA256="$checksum" WORK_XDRIP_SIGNER_SHA256="$pin" WORK_XDRIP_VERSION_CODE=1 WORK_XDRIP_VERSION_NAME=0.1-sim \
    bash tests/work-apk/build-entry-probe.sh "$out" functional
elif [[ "${2:-}" == --functional-preview || "${2:-}" == --near-expiry ]]; then
  WORK_XDRIP_SIGNER_SHA256="$pin" WORK_XDRIP_VERSION_CODE=1 WORK_XDRIP_VERSION_NAME=0.1-sim bash tests/work-apk/build-entry-probe.sh "$out" functional
else
  WORK_XDRIP_SIGNER_SHA256="$pin" WORK_XDRIP_VERSION_CODE=1 WORK_XDRIP_VERSION_NAME=0.1-sim bash tests/work-apk/build-probe.sh "$out"
fi
