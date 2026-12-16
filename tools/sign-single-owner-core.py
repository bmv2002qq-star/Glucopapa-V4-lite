#!/usr/bin/env python3
"""Sign one approved CORE locally; verify exact upgrade before retaining any APK."""
import argparse
import base64
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import runpy
import stat
import subprocess
import sys
import tempfile

OWNER_CORE = "929f5562a88131b30a01cd10dd783442a293cfaa1ab0b82ec92026d76c30649b"
BASELINE = "622e4cd5cede605f5443ecacafcd5b0d17148e3e788fb81d5b878215e8d95d51"
BASELINE_VERSION = 1002
HERE = Path(__file__).resolve().parent


def require(ok):
    if not ok:
        raise ValueError()


def unique(pairs):
    out = {}
    for key, value in pairs:
        require(key not in out)
        out[key] = value
    return out


def run(args, env):
    return subprocess.run(args, env=env, capture_output=True, check=True, timeout=90).stdout


def load_core_material(local_path, local_pass, bundle_text):
    # Choose a single credential source. The local lane never loads companion keys.
    if local_path is not None:
        require(not bundle_text)
        require(re.fullmatch(r"[A-Za-z0-9_-]{24,160}", local_pass) is not None)
        fd = os.open(local_path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
        with os.fdopen(fd, "rb") as stream:
            info = os.fstat(stream.fileno())
            require(stat.S_ISREG(info.st_mode) and info.st_uid == os.getuid()
                    and (info.st_mode & 0o077) == 0 and 500 <= info.st_size <= 8192)
            core = stream.read(8193)
            require(len(core) == info.st_size)
        return core, local_pass
    require(not local_pass)
    require(0 < len(bundle_text) < 48 * 1024)
    bundle = json.loads(bundle_text, object_pairs_hook=unique)
    require(isinstance(bundle, dict) and set(bundle) == {"schema", "keys", "password"} and bundle["schema"] == 1)
    require(isinstance(bundle["keys"], dict) and set(bundle["keys"]) == {"core", "m01", "m02", "m03"})
    password = bundle["password"]
    require(isinstance(password, str) and re.fullmatch(r"[A-Za-z0-9_-]{24,160}", password))
    core = base64.b64decode(bundle["keys"]["core"], validate=True)
    require(500 <= len(core) <= 8192)
    return core, password


def main():
    a = argparse.ArgumentParser(description=__doc__)
    for name in ("sdk-tools", "baseline", "unsigned", "private-output-dir"):
        a.add_argument("--"+name, type=Path, required=True)
    a.add_argument("--existing-core-store", type=Path,
                   help="Existing private Linux CORE PKCS#12 only; no companion stores")
    a.add_argument("--unsigned-sha256", required=True)
    a.add_argument("--approved-module-spki-sha256", required=True)
    a.add_argument("--approved-reference-catalog-sha256")
    a.add_argument("--candidate-version", required=True, type=int)
    opts = a.parse_args()
    os.umask(0o077)
    # Do not forward the bundle to any child process, including before signing.
    raw = os.environ.pop("V4_ANDROID_SIGNING_BUNDLE", "")
    local_pass = os.environ.pop("V4_CORE_STORE_PASSWORD", "")
    env = {"PATH": "/usr/bin:/bin", "LANG": "C", "LC_ALL": "C"}
    sdk = opts.sdk_tools.resolve(strict=True)
    signer, aapt, dexdump, zipalign = (str(sdk / p) for p in ("apksigner", "aapt2", "dexdump", "zipalign"))
    require(all(Path(p).is_file() for p in (signer, aapt, dexdump, zipalign)))
    baseline, unsigned = opts.baseline.resolve(strict=True), opts.unsigned.resolve(strict=True)
    output_dir = opts.private_output_dir.resolve(strict=True)
    require(output_dir.is_dir() and output_dir.stat().st_uid == os.getuid()
            and (output_dir.stat().st_mode & 0o077) == 0)
    final = output_dir / "core-owner.apk"
    require(not os.path.lexists(final))
    gate = runpy.run_path(str(HERE / "verify-signed-core-upgrade.py"))
    require(gate["digest"](baseline) == BASELINE)
    gate["baseline_certificate"](baseline, signer, OWNER_CORE)
    old, _ = gate["manifest"](baseline, aapt, "Baseline")
    version, _ = gate["manifest"](unsigned, aapt, "Candidate")
    require(old == BASELINE_VERSION and version == opts.candidate_version and version > old)
    require(gate["digest"](unsigned) == gate["checked_digest"](opts.unsigned_sha256))
    module = gate["checked_digest"](opts.approved_module_spki_sha256)
    gate["reference_material"](unsigned, opts.approved_reference_catalog_sha256)
    gate["module_material"](unsigned, module, dexdump)
    run([zipalign, "-c", "4", str(unsigned)], env)
    # Reject an APK that already has any recognized signature; the independent
    # payload check also rejects signing-related entries outside its contract.
    existing = subprocess.run([signer, "verify", str(unsigned)], env=env, capture_output=True, timeout=90)
    require(existing.returncode != 0)
    core, password = load_core_material(opts.existing_core_store, local_pass, raw)
    del raw, local_pass
    with tempfile.TemporaryDirectory(prefix=".core-sign-", dir=output_dir) as work:
        signed = Path(work) / "candidate.apk"
        with tempfile.TemporaryDirectory(prefix="gp-core-", dir="/dev/shm") as tmp:
            store = Path(tmp) / "core.p12"
            store.write_bytes(core)
            del core
            key_env = dict(env, GP_CORE_PASS=password)
            del password
            der = run(["/usr/bin/keytool", "-exportcert", "-storetype", "PKCS12",
                       "-keystore", str(store), "-alias", "glucopapa", "-storepass:env",
                       "GP_CORE_PASS"], key_env)
            require(hmac.compare_digest(hashlib.sha256(der).hexdigest(), OWNER_CORE))
            require(gate["digest"](unsigned) == opts.unsigned_sha256)
            run([signer, "sign", "--ks", str(store), "--ks-type", "PKCS12", "--ks-key-alias",
                 "glucopapa", "--ks-pass", "env:GP_CORE_PASS", "--key-pass", "env:GP_CORE_PASS",
                 "--v1-signing-enabled", "false", "--v2-signing-enabled", "true",
                 "--v3-signing-enabled", "true", "--v4-signing-enabled", "false",
                 "--out", str(signed), str(unsigned)], key_env)
            key_env.clear()
        run([zipalign, "-c", "4", str(signed)], env)
        reference_args = (["--approved-reference-catalog-sha256", opts.approved_reference_catalog_sha256]
                          if opts.approved_reference_catalog_sha256 is not None else [])
        run([sys.executable, str(HERE / "verify-signed-core-upgrade.py"),
             "--apksigner", signer, "--aapt2", aapt, "--dexdump", dexdump,
             "--baseline", str(baseline), "--baseline-version", str(BASELINE_VERSION),
             "--baseline-sha256", BASELINE, "--candidate", str(signed),
             "--candidate-version", str(opts.candidate_version), "--approved-cert", OWNER_CORE,
             "--unsigned", str(unsigned), "--unsigned-sha256", opts.unsigned_sha256,
             "--require-restore", "--approved-module-spki-sha256", module, *reference_args], env)
        signed.chmod(0o600)
        os.link(signed, final)  # Atomic and fails if an output already exists.
    print("V4_SINGLE_OWNER_CORE_SIGNED_AND_PREFLIGHT_VERIFIED")


if __name__ == "__main__":
    try:
        main()
    except Exception:
        print("V4_SINGLE_OWNER_CORE_SIGNING_STOPPED; no new APK retained", file=sys.stderr)
        raise SystemExit(1) from None
