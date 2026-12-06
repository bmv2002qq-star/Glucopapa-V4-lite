#!/usr/bin/env bash
# Prints identity from a locally supplied, signed APK; does not establish its origin or trust.
set -euo pipefail
if [[ $# != 1 || ! -f "$1" ]]; then
  printf 'Usage: %s <xDrip APK from a verified source>\n' "$0" >&2
  exit 2
fi
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
: "${sdk:?Set ANDROID_SDK_ROOT}"
tool="$sdk/build-tools/34.0.0"
apk="$(realpath -- "$1")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
# Copy once, so manifest, signature and delivered digest always describe the same bytes.
cp -- "$apk" "$tmp/input.apk"
apk="$tmp/input.apk"
"$tool/apksigner" verify --min-sdk-version 34 --max-sdk-version 36 --verbose --print-certs \
  "$apk" > "$tmp/signers.txt"
if ! grep -qx 'Number of signers: 1' "$tmp/signers.txt"; then
  printf 'Expected exactly one APK signer.\n' >&2
  exit 3
fi
"$tool/aapt" dump badging "$apk" > "$tmp/badging.txt"
line="$(sed -n '1p' "$tmp/badging.txt")"
name="$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<< "$line")"
version="$(sed -n "s/^package:.* versionCode='\([0-9]*\)'.*/\1/p" <<< "$line")"
cert="$(sed -nE 's/^Signer #1 certificate SHA-256 digest: ([a-f0-9]{64})$/\1/p' "$tmp/signers.txt")"
if [[ "$name" != com.eveningoutpost.dexdrip || ! "$version" =~ ^[1-9][0-9]*$ || ! "$cert" =~ ^[a-f0-9]{64}$ ]]; then
  printf 'Unexpected APK package, version, or signer format.\n' >&2
  exit 3
fi
read -r digest _ < <(sha256sum "$apk")
printf 'package=%s\nversionCode=%s\ncertificateSha256=%s\napkSha256=%s\n' "$name" "$version" "$cert" "$digest"
printf 'Signature verified for Android API 34–36. The APK origin must be verified independently; this does not approve the source.\n' >&2
