#!/usr/bin/env bash
# Download only the publisher's exact APK into temporary CI artifacts. Never redistribute it.
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${1:?output}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
mkdir -p "$1"
out="$(realpath "$1")"
file="$out/official-xdrip.apk"
url="https://github.com/NightscoutFoundation/xDrip/releases/download/2026.11.20/xDrip-plus-20261120-99484ef.apk"
digest="9554f1088f3bb8f2f4339ec7bf058e9b38b431e83621128999eb689fe99d661b"
cert="99456ae315ae438c4dde60b5a5c2a18f20f725662905e7e4827a79d9ee1c86f4"
version="1603091400"
release="99484ef-2026.11.20"
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
curl --proto '=https' --proto-redir '=https' --location --fail --silent --show-error \
  --connect-timeout 15 --max-time 90 --max-filesize 30000000 -o "$file" "$url"
python3 tools/check-xdrip-apk-pin.py "$file" --build-tools "$tools" \
  --installed-version-code "$version" --installed-version-name "$release" \
  --approved-cert-sha256 "$cert" --published-apk-sha256 "$digest"
python3 tools/check-installed-xdrip.py --offline-apk --build-tools "$tools" --trusted-apk "$file"
mode="${2:-}"
if [[ "$mode" == --verify-only ]]; then exit 0; fi
app_pin="$digest"
if [[ "$mode" == --wrong-digest ]]; then
  # Exact publisher APK is still independently verified above. Only CORE's test pin differs.
  app_pin="$(printf 'different synthetic pin' | sha256sum | cut -d ' ' -f 1)"
elif [[ -n "$mode" ]]; then
  echo "Unknown xDrip evidence mode" >&2
  exit 2
fi
WORK_XDRIP_SIGNER_SHA256="$cert" WORK_XDRIP_VERSION_CODE="$version" WORK_XDRIP_VERSION_NAME="$release" WORK_XDRIP_APK_SHA256="$app_pin" \
  bash tests/work-apk/build-entry-probe.sh "$out" functional
