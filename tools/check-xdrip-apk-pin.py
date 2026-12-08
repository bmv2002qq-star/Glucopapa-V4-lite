#!/usr/bin/env python3
"""Read a verified app package identity offline; never connect to a phone."""
import argparse
import hashlib
import pathlib
import re
import subprocess
import sys


def run(tool, *args):
    return subprocess.run([str(tool), *map(str, args)], check=True, text=True,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                          timeout=30).stdout


def pin(badging, certificates, approved, installed_version, installed_name):
    package, = re.findall(r"(?m)^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging)
    name, version, release = package
    if name != "com.eveningoutpost.dexdrip":
        raise ValueError("package is not xDrip+")
    if not re.fullmatch(r"[1-9][0-9]{0,17}", version) or version != installed_version:
        raise ValueError("APK versionCode does not match the installed version")
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._+-]{0,79}", release) or release != installed_name:
        raise ValueError("APK versionName does not match the installed release")
    signers = re.findall(r"(?mi)^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$", certificates)
    if len(signers) != 1 or signers[0].lower() != approved:
        raise ValueError("single certificate must match the independently approved SHA-256")
    return version, signers[0].lower()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=pathlib.Path, help="independently sourced xDrip+ APK")
    parser.add_argument("--build-tools", required=True, type=pathlib.Path)
    parser.add_argument("--installed-version-code", required=True)
    parser.add_argument("--installed-version-name", required=True)
    parser.add_argument("--approved-cert-sha256", required=True)
    parser.add_argument("--published-apk-sha256", required=True)
    args = parser.parse_args()
    approved = args.approved_cert_sha256.lower()
    if not re.fullmatch(r"[0-9a-f]{64}", approved):
        parser.error("approved certificate SHA-256 must have 64 hex digits")
    published = args.published_apk_sha256.lower()
    if not re.fullmatch(r"[0-9a-f]{64}", published):
        parser.error("published APK SHA-256 must have 64 hex digits")
    if not args.apk.is_file() or args.apk.suffix.lower() != ".apk":
        parser.error("an APK file is required")
    try:
        apk = args.apk.resolve()
        with apk.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != published:
                raise ValueError("APK bytes do not match the published SHA-256")
        tools = args.build_tools.resolve()
        badging = run(tools / "aapt", "dump", "badging", apk)
        certs = run(tools / "apksigner", "verify", "--min-sdk-version", "36",
                    "--max-sdk-version", "36", "--print-certs", apk)
        version, cert = pin(badging, certs, approved, args.installed_version_code, args.installed_version_name)
    except (OSError, subprocess.SubprocessError, ValueError) as error:
        print(str(error) if isinstance(error, ValueError) else "APK identity could not be verified", file=sys.stderr)
        return 1
    print("WORK_XDRIP_VERSION_CODE=" + version)
    print("WORK_XDRIP_SIGNER_SHA256=" + cert)
    print("WORK_XDRIP_VERSION_NAME=" + args.installed_version_name)
    return 0


if __name__ == "__main__":
    sys.exit(main())
