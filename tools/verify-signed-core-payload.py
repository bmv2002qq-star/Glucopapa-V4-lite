#!/usr/bin/env python3
"""Verify that signing a CORE changes the signature, not the ZIP payload."""
import hashlib
import pathlib
import re
import subprocess
import sys
import zipfile

LIMIT = 64 * 1024 * 1024

def require(cond, message):
    if not cond:
        raise ValueError(message)

def inventory(path):
    with zipfile.ZipFile(path) as apk:
        records = {}
        total = 0
        for entry in apk.infolist():
            name = entry.filename
            path_parts = name.rstrip("/").split("/")
            require(name not in records and "\\" not in name and not any(x in ("", ".", "..") for x in path_parts),
                    "Duplicate or invalid APK member")
            require(not (name.upper().startswith("META-INF/") and name.upper().endswith((".SF",".RSA",".DSA",".EC"))),
                    "Unexpected v1 signing member")
            total += entry.file_size
            require(total <= LIMIT, "APK payload exceeds inspection limit")
            records[name] = (entry.file_size, hashlib.sha256(apk.read(entry)).hexdigest())
        require("AndroidManifest.xml" in records and "classes.dex" in records, "APK payload incomplete")
        return records

def main(argv):
    if len(argv) != 6:
        raise SystemExit("Expected apksigner, unsigned, signed, intended input SHA-256 and signing certificate SHA-256")
    signer, unsigned, signed, expected_input, expected_cert = argv[1:]
    unsigned, signed = pathlib.Path(unsigned), pathlib.Path(signed)
    require(all(re.fullmatch("[0-9a-f]{64}", pin) for pin in (expected_input,expected_cert)), "Invalid verification pin")
    require(unsigned != signed and all(0 < p.stat().st_size <= LIMIT for p in (unsigned,signed)), "Invalid APK input")
    raw = unsigned.read_bytes()
    require(hashlib.sha256(raw).hexdigest() == expected_input, "Unsigned input hash mismatch")
    require(b"APK Sig Block 42" not in raw, "Input APK already contains a signing block")
    report = subprocess.run([signer,"verify","--min-sdk-version","36","--max-sdk-version","36",
                             "--verbose","--print-certs",str(signed)],text=True,capture_output=True,timeout=30)
    require(report.returncode == 0, "Signed APK failed Android 16 signature verification")
    require(bool(re.search(r"(?m)^Verified using v3 scheme .*: true$",report.stdout)), "APK v3 signature not verified")
    certs = re.findall(r"(?m)^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$",report.stdout)
    require(certs == [expected_cert], "Signer does not match the approved certificate")
    left,right = inventory(unsigned),inventory(signed)
    require(left == right, "Signed APK payload differs from the approved unsigned input")
    print("GP167 TEMPORARY SIGNATURE PAYLOAD PASS",len(left),expected_input,hashlib.sha256(signed.read_bytes()).hexdigest())

if __name__ == "__main__":
    try:
        main(sys.argv)
    except (ValueError,OSError,RuntimeError,zipfile.BadZipFile,subprocess.SubprocessError) as error:
        raise SystemExit(str(error))
