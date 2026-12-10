#!/usr/bin/env python3
"""Thin unattended wrapper for the existing V4 builder; no app code or publishing."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import tempfile

ROLES = ("core", "m01", "m02", "m03")
PIN_FILE = Path("release/signing-pins.json")
ALIAS = "glucopapa"
SECRET_NAME = "V4_ANDROID_SIGNING_BUNDLE"


def require(test, message):
    if not test:
        raise ValueError(message)


def object_unique(pairs):
    out = {}
    for k, v in pairs:
        require(k not in out, "Duplicate signing configuration field")
        out[k] = v
    return out


def official_checkout():
    return subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()


def release_material(staging, raw):
    require(raw, "V4_ANDROID_SIGNING_BUNDLE is not configured; release signing cannot proceed")
    require(len(raw) < 48 * 1024, "Signing secret exceeds the repository secret size limit")
    try:
        data = json.loads(raw, object_pairs_hook=object_unique)
    except (ValueError, TypeError):
        raise ValueError("Malformed signing secret; expected the approved bundle format") from None
    require(isinstance(data, dict) and set(data) == {"schema", "password", "keys"}
            and data["schema"] == 1, "Unexpected signing bundle format")
    password = data["password"]
    require(isinstance(password, str) and re.fullmatch(r"[A-Za-z0-9_-]{24,160}", password),
            "Invalid signing bundle password")
    entries = data["keys"]
    require(isinstance(entries, dict) and set(entries) == set(ROLES),
            "All four stored keystores must be configured")
    for role in ROLES:
        encoded = entries[role]
        require(isinstance(encoded, str), "Invalid keystore encoding")
        try:
            p12 = base64.b64decode(encoded, validate=True)
        except (ValueError, TypeError):
            raise ValueError("Invalid keystore encoding") from None
        require(500 <= len(p12) <= 8192, "Unexpected stored keystore size")
        path = staging / f"{role}.p12"
        path.write_bytes(p12)
        path.chmod(0o600)
    require(PIN_FILE.is_file() and not PIN_FILE.is_symlink(),
            "Trusted release certificate fingerprints are not committed")
    pins = json.loads(PIN_FILE.read_text(encoding="utf-8"), object_pairs_hook=object_unique)
    require(isinstance(pins, dict) and set(pins) == set(ROLES)
            and all(isinstance(v, str) and re.fullmatch(r"[0-9a-f]{64}", v) for v in pins.values())
            and len(set(pins.values())) == len(ROLES), "Invalid trusted release fingerprints")
    return password, pins


def validation_material(staging, env):
    password = secrets.token_urlsafe(32)
    pins = {}
    java = Path(env["JAVA_HOME"]) / "bin" / "keytool"
    key_env = dict(env, GP_CI_EPHEMERAL_PASS=password)
    for role in ROLES:
        key = staging / f"{role}.p12"
        args = ["-storepass:env", "GP_CI_EPHEMERAL_PASS", "-alias", ALIAS, "-keystore", key]
        subprocess.run([java, "-genkeypair", "-storetype", "PKCS12", "-keyalg", "RSA",
                        "-keysize", "2048", "-validity", "2", "-dname",
                        f"CN=V4 disposable CI {role}", *args], env=key_env, check=True)
        cert = subprocess.check_output([java, "-exportcert", *args], env=key_env)
        pins[role] = hashlib.sha256(cert).hexdigest()
    return password, pins


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--mode", choices=("validation", "release"), required=True)
    p.add_argument("--version", type=int, required=True)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--trusted-xdrip", type=Path, required=True)
    a = p.parse_args()
    os.umask(0o077)
    require(2 <= a.version <= 999999999, "Invalid APK version")
    rev = official_checkout()
    require(re.fullmatch(r"[a-f0-9]{40}", rev), "Invalid checkout revision")
    temp_root = Path(os.environ["RUNNER_TEMP"]).resolve(strict=True)
    output = a.output.resolve()
    require(output.parent == temp_root and not output.exists(),
            "Output must be a new directory directly in RUNNER_TEMP")
    donor = a.trusted_xdrip.resolve(strict=True)
    require(donor.is_relative_to(temp_root) and donor.is_file(), "Expected the verified xDrip APK")
    secret = os.environ.pop(SECRET_NAME, "")
    env = dict(os.environ, PYTHONDONTWRITEBYTECODE="1")
    with tempfile.TemporaryDirectory(prefix="v4-ci-keys-", dir=temp_root) as d:
        staging = Path(d)
        if a.mode == "release":
            password, pins = release_material(staging, secret)
            # GitHub masks the entire secret, not individual elements of JSON.
            print("::add-mask::" + password, flush=True)
        else:
            require(not secret, "Validation must not receive a release signing secret")
            password, pins = validation_material(staging, env)
        expected = staging / "expected.json"
        expected.write_text(json.dumps({
            "purpose": "owner-approved-pins",
            "declaredSourceCommit": rev,
            "components": {r: {"versionCode": a.version, "certificateSha256": pins[r]} for r in ROLES}
        }), encoding="utf-8")
        signing = dict(env)
        for role in ROLES:
            prefix = "V4_" + role.upper()
            signing.update({prefix + "_KEYSTORE": str(staging / f"{role}.p12"),
                            prefix + "_ALIAS": ALIAS, prefix + "_PASS": password})
        subprocess.run([sys.executable, "-B", "tools/build-owner-work-set.py", "--personal-recovery",
                        "--expected", expected, "--out", output, "--trusted-xdrip-apk", donor],
                       env=signing, check=True)
        signing.clear()
        subprocess.run([sys.executable, "-B", "tools/verify-work-set.py", "verify",
                        "--personal-recovery", "--expected", expected, "--apks", output,
                        "--build-tools", Path(env["ANDROID_SDK_ROOT"]) / "build-tools/34.0.0",
                        "--inventory", output / "apk-inventory.json"], env=env, check=True)
    subprocess.run(["sha256sum", "-c", "SHA256SUMS"], cwd=output, check=True)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError, KeyError) as e:
        print(f"V4 build rejected: {e}", file=sys.stderr)
        sys.exit(1)
