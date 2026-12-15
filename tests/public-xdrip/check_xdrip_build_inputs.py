#!/usr/bin/env python3
"""Optional V4 release preflight: compare xDrip build inputs to separately approved pins.

Run in a trusted build environment before compiling a candidate that claims
full xDrip verification. Pass a separately approved JSON file, not an export
of the build environment. This checks inputs only; it neither inspects the
compiled APK nor establishes source approval/CGM provenance. LAB without
xDrip pins is deliberately outside this preflight.
"""
import json
import os
import re
import sys
from pathlib import Path

PACKAGE = "com.eveningoutpost.dexdrip"
AUTHORITY = PACKAGE + ".contentprovider"
FIELDS = {
    "signerSha256": ("WORK_XDRIP_SIGNER_SHA256", r"[0-9a-f]{64}"),
    "versionCode": ("WORK_XDRIP_VERSION_CODE", r"[1-9][0-9]{0,17}"),
    "versionName": ("WORK_XDRIP_VERSION_NAME", r"[A-Za-z0-9][A-Za-z0-9._+\-]{0,79}"),
    "apkSha256": ("WORK_XDRIP_APK_SHA256", r"[0-9a-f]{64}"),
}

def distinct_keys(pairs):
    data = {}
    for key, value in pairs:
        if key in data:
            raise ValueError("duplicate approved field")
        data[key] = value
    return data

def validate(approved, environ):
    if type(approved) is not dict or approved.keys() != (FIELDS.keys() | {"package", "authority"}):
        raise ValueError("wrong approved profile fields")
    if approved["package"] != PACKAGE or approved["authority"] != AUTHORITY:
        raise ValueError("unsupported provider identity")
    for name, (var, pattern) in FIELDS.items():
        expected = approved[name]
        if (type(expected) is not str or not re.fullmatch(pattern, expected)
                or (name.endswith("Sha256") and expected == "0" * 64)):
            raise ValueError("invalid approved field: " + name)
        if environ.get(var) != expected:
            raise ValueError("missing or different build input: " + name)

def main(argv):
    if len(argv) != 2:
        return 2
    try:
        with Path(argv[1]).open("rb") as source:
            raw = source.read(4097)
        if len(raw) > 4096:
            raise ValueError("approved profile exceeds size limit")
        validate(json.loads(raw.decode("utf-8"), object_pairs_hook=distinct_keys), os.environ)
    except (OSError, UnicodeError, ValueError, RecursionError) as error:
        # Never echo the profile path, values, or JSON parse context.
        if type(error) is ValueError:
            print("xDrip full verification refused: " + str(error), file=sys.stderr)
        else:
            print("xDrip full verification refused: unreadable approved profile", file=sys.stderr)
        return 2
    print("xDrip full-verification inputs match approved profile")
    return 0

if __name__ == "__main__":
    sys.exit(main(sys.argv))
