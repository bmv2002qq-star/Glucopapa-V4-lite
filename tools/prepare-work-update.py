#!/usr/bin/env python3
"""Prepare exactly one owner APK update offline. Does not sign, install, or upload."""
import argparse
import ctypes
import hashlib
import importlib.util
import json
import os
import pathlib
import stat
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location(
    "work_update_policy", pathlib.Path(__file__).with_name("check-work-update.py"))
policy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(policy)
verify = policy.verify
MAX_APK = 256 * 1024 * 1024


def read_pins(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size > 65536:
        raise ValueError("Expected a bounded trusted pin file")
    pins = verify.config(path)
    if pins["purpose"] != "owner-approved-pins":
        raise ValueError("QA pins cannot prepare an owner update")
    return pins


def approved_change(before, after, role):
    for current in verify.ROLES:
        old, new = before["components"][current], after["components"][current]
        if old["certificateSha256"] != new["certificateSha256"]:
            raise ValueError("Signing certificate changed: " + current)
        if current == role:
            if new["versionCode"] <= old["versionCode"]:
                raise ValueError("Replacement must have a strictly newer version: " + role)
        elif old != new:
            raise ValueError("More than one role changed: " + current)


def copy_checked(src, dst):
    """Copy only a bounded regular file, without following a leaf symlink."""
    h = hashlib.sha256()
    fd = os.open(src, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    with os.fdopen(fd, "rb") as src_file:
        before = os.fstat(src_file.fileno())
        if not stat.S_ISREG(before.st_mode) or not 0 < before.st_size <= MAX_APK:
            raise ValueError("Expected a bounded regular APK: " + src.name)
        size = 0
        with dst.open("xb") as out:
            while chunk := src_file.read(1024 * 1024):
                size += len(chunk)
                if size > before.st_size:
                    raise ValueError("Source APK changed while copying: " + src.name)
                h.update(chunk)
                out.write(chunk)
            after = os.fstat(src_file.fileno())
            if size != before.st_size or (before.st_size, before.st_mtime_ns, before.st_ctime_ns) != (
                    after.st_size, after.st_mtime_ns, after.st_ctime_ns):
                raise ValueError("Source APK changed while copying: " + src.name)
            out.flush()
            os.fsync(out.fileno())
    return h.hexdigest(), size


def json_bytes(obj):
    return (json.dumps(obj, sort_keys=True, indent=2) + "\n").encode("utf-8")


def publish_new(staged, target):
    """Rename atomically without replacing any existing name, even an empty dir."""
    if not sys.platform.startswith("linux"):
        raise ValueError("Atomic no-overwrite publication requires Linux or WSL")
    rename = getattr(ctypes.CDLL(None, use_errno=True), "renameat2", None)
    if rename is None:
        raise ValueError("Atomic no-overwrite rename is unavailable on this platform")
    rename.argtypes = [ctypes.c_int, ctypes.c_char_p, ctypes.c_int, ctypes.c_char_p, ctypes.c_uint]
    rename.restype = ctypes.c_int
    # Same parent filesystem; no unsafe check-then-rename fallback.
    if rename(-100, os.fsencode(staged), -100, os.fsencode(target), 1) != 0:
        err = ctypes.get_errno()
        raise OSError(err, os.strerror(err), str(target))


def prepare(current, current_pins, candidate_pins, role, replacement, out, build_tools,
            *, replacement_sha256=None):
    if role not in verify.ROLES:
        raise ValueError("Unexpected component role")
    if replacement_sha256 is not None and not verify.gate.SHA.fullmatch(replacement_sha256):
        raise ValueError("Expected an independent lowercase SHA-256")
    current = current.resolve(strict=True)
    if not current.is_dir():
        raise ValueError("Expected a baseline APK directory")
    parent = out.parent.resolve(strict=True)
    target = parent / out.name
    if target.is_relative_to(current):
        raise ValueError("Output must be separate from the baseline")
    if not parent.is_dir() or os.path.lexists(target):
        raise ValueError("Output must be a new and separate directory")
    if any(p.resolve(strict=True).is_relative_to(current) for p in (current_pins, candidate_pins)):
        raise ValueError("Trust files must be independent of the baseline folder")
    before, after = read_pins(current_pins), read_pins(candidate_pins)
    approved_change(before, after, role)

    # Match the exact declared baseline before staging; never mutate it.
    inv = current / "apk-inventory.json"
    if inv.is_symlink() or not inv.is_file() or inv.stat().st_size > 65536:
        raise ValueError("Expected the verified baseline inventory")
    declared = json.loads(inv.read_text(encoding="utf-8"), object_pairs_hook=verify.no_duplicates)
    baseline = verify.inspect(current, before, build_tools)
    if baseline != declared:
        raise ValueError("Baseline inventory does not match the exact APKs")
    old = {entry["role"]: entry for entry in baseline["apk"]}

    with tempfile.TemporaryDirectory(prefix=".v4-update-", dir=parent) as temporary:
        stage = pathlib.Path(temporary) / "complete"
        stage.mkdir(mode=0o700)
        identities = {}
        for part in verify.ROLES:
            name = part + ".apk"
            digest, size = copy_checked(replacement if part == role else current / name, stage / name)
            if part != role and (digest, size) != (old[part]["sha256"], old[part]["bytes"]):
                raise ValueError("Baseline APK changed while copying: " + part)
            if part == role and replacement_sha256 is not None and digest != replacement_sha256:
                raise ValueError("Replacement SHA-256 does not match")
            identities[part] = (digest, size)
        result = verify.inspect(stage, after, build_tools)
        if any(identities[x["role"]] != (x["sha256"], x["bytes"]) for x in result["apk"]):
            raise ValueError("Staged APK bytes changed during inspection")
        changes = policy.plan(baseline, result)
        if len(changes) != 1 or changes[0]["role"] != role:
            raise ValueError("Staged output is not the requested single-role update")

        # The set declaration does not assert source provenance of inherited APKs.
        lineage = {"schema": "glucopapa-v4-lite-owner-update-v1", "scope": "offline-bytes-only",
                   "baselineSetDeclaredCommit": baseline["declaredSourceCommit"],
                   "baselineInventoryCanonicalSha256": hashlib.sha256(json_bytes(baseline)).hexdigest(),
                   "replacementDeclaredSourceCommit": after["declaredSourceCommit"],
                   "change": changes[0],
                   "retainedApkSha256": {r: old[r]["sha256"] for r in verify.ROLES if r != role}}
        files = {
            "apk-inventory.json": json_bytes(result),
            "SHA256SUMS": "".join(x["sha256"] + "  " + x["file"] + "\n" for x in result["apk"]).encode("ascii"),
            "update-lineage.json": json_bytes(lineage),
        }
        for name, content in files.items():
            with (stage / name).open("xb") as output_file:
                output_file.write(content)
                output_file.flush()
                os.fsync(output_file.fileno())
        publish_new(stage, target)
    return {"scope": "offline-package-prepared", "change": changes[0], "installationPerformed": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for option in ("current", "current-pins", "candidate-pins", "replacement", "out", "build-tools"):
        parser.add_argument("--" + option, required=True, type=pathlib.Path)
    parser.add_argument("--role", choices=verify.ROLES, required=True)
    parser.add_argument("--replacement-sha256", help="Independently expected SHA-256 for the new APK")
    args = parser.parse_args()
    try:
        print(json.dumps(prepare(**vars(args)), separators=(",", ":")))
        return 0
    except (OSError, ValueError, subprocess.SubprocessError, verify.zipfile.BadZipFile) as exc:
        print("REJECTED: " + str(exc), file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
