#!/usr/bin/env python3
"""Narrow packaging gate for CORE and recording APKs. Not a clinical or runtime validation."""
import argparse
import hashlib
import pathlib
import re
import subprocess
import sys
import zipfile

PACKAGE = {x: "org.glukopapa.v4.lite." + x for x in ("core", "m01", "m02", "m03")}
SHA = re.compile(r"[0-9a-f]{64}")
SIGNER = re.compile(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$", re.M)
NON_WORK = re.compile(r"(?:\.g0\.|[./_-](?:qa|demo|fixture|testdata|synthetic)[./_-]|portprobe|ledgerprobe|sourcecheck|ProbeJournal|JournalScreenInstrument|TypedFixtureStore)", re.I)
RESEARCH_PATH = re.compile(r"(?:^|[/.])research(?:[/.]|$)", re.I)
DEX_CLASS = re.compile(rb"Lorg/glukopapa/v4/lite/[^;\x00]{1,180};")
QA_RECEIPT_CLASS = re.compile(r"\.(?:QaLedgerBackup|QaLedgerRestore|NativeRestore(?:Receipt|Loss)Instrument)(?:[$;])")
INITIAL_DB = re.compile(r"\.(?:db|sqlite3?|db-wal|db-shm)$", re.I)


def cmd(tool, *args):
    completed = subprocess.run([str(tool), *map(str, args)], check=True,
                               capture_output=True, text=True, timeout=45)
    return completed.stdout


def check(apk, comp, expected, tools, *, functional_bound_qa=False, functional_bound_restore_qa=False, personal_recovery=False):
    if not SHA.fullmatch(expected):
        raise ValueError("expected a pinned SHA-256 certificate")
    if not apk.is_file() or apk.stat().st_size > 256 * 1024 * 1024:
        raise ValueError("missing APK or beyond inspection limit")
    signed = cmd(tools / "apksigner", "verify", "--min-sdk-version", "34", "--max-sdk-version", "36",
                 "--verbose", "--print-certs", apk)
    if SIGNER.findall(signed) != [expected] or not re.search(r"^Verified using v[23](?:\.1)? scheme .*: true$", signed, re.M):
        raise ValueError("APK signature does not match the sole expected signer")
    manifest = cmd(tools / "aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    identity = re.findall(r'^\s*A: package="([^"]+)"', manifest, re.M)
    if identity != [PACKAGE[comp]]:
        raise ValueError("unexpected WORK package name")
    if re.search(r"^\s*E: instrumentation\b", manifest, re.M):
        raise ValueError("instrumentation is not allowed in WORK")
    if NON_WORK.search(manifest):
        raise ValueError("test or demo manifest marker")
    if not re.search(r"allowBackup\([^)]*\)=false\s*$", manifest, re.M):
        raise ValueError("WORK backup must use app-controlled export")
    # Personal recording is neither a QA surface nor evidence of a finished restore flow.
    core_marker="org.glukopapa.v4.lite.personalRecoveryCoreV1"
    entry_marker="org.glukopapa.v4.lite.personalRecoveryEntryV1"
    personal_marked=core_marker in manifest or entry_marker in manifest
    if personal_marked != personal_recovery:
        raise ValueError("personal recording mode mismatch")
    if personal_recovery:
        if functional_bound_qa or functional_bound_restore_qa or comp not in ("core","m02","m03"):
            raise ValueError("personal recording cannot combine with QA")
        marker=core_marker if comp=="core" else entry_marker
        forbidden=entry_marker if comp=="core" else core_marker
        provider="PersonalRecoveryAttemptProvider" if comp=="core" else "PersonalRecoveryEntryProvider"
        authority=PACKAGE[comp]+(".attempts" if comp=="core" else ".recovery")
        if (marker not in manifest or forbidden in manifest or provider not in manifest or authority not in manifest
                or "internalAttemptV2" in manifest or "protectedFirstRestoreTest" in manifest
                or "WorkFunctionalBoundRestoreHost" in manifest):
            raise ValueError("unexpected personal recording manifest")
        recovery_activity="PersonalRecoveryRestoreActivity"
        if (recovery_activity in manifest) != (comp=="core"):
            raise ValueError("unexpected personal recovery Activity scope")
        if comp=="core":
            nodes=[part for part in re.split(r"(?m)^ +E: ", manifest)
                   if part.startswith("activity ") and re.search(
                       r'(?m)^ +A: http://schemas\.android\.com/apk/res/android:name\(0x[0-9a-f]+\)="'
                       r'org\.glukopapa\.v4\.lite\.working\.PersonalRecoveryRestoreActivity"', part)]
            if len(nodes)!=1 or not re.search(
                    r"(?m)^ +A: http://schemas\.android\.com/apk/res/android:exported\(0x[0-9a-f]+\)=false\s*$", nodes[0]):
                raise ValueError("personal restore Activity must be explicitly non-exported")
    if functional_bound_restore_qa and not functional_bound_qa:
        raise ValueError("Functional restore proof requires separately marked QA CORE")
    if functional_bound_qa:
        test_flag = re.findall(r"testOnly\([^)]*\)=([^\n]+)", manifest)
        if (comp != "core" or [x.strip() for x in test_flag] != ["true"]
                or "org.glukopapa.v4.lite.functionalLedgerV2" not in manifest
                or "org.glukopapa.v4.lite.core.attempts" not in manifest
                or "WorkBackupActivity" in manifest or "WorkCoreV2FilesActivity" in manifest
                or ("WorkFunctionalBoundRestoreHost" in manifest) != functional_bound_restore_qa):
            raise ValueError("Functional bound QA manifest does not match its isolated mode")
    for flag in ("debuggable", "testOnly", "grantUriPermissions"):
        for found in re.findall(rf"{flag}\([^)]*\)=([^\n]+)", manifest):
            if found.strip() != "false" and not (functional_bound_qa and flag == "testOnly"):
                raise ValueError("unsafe manifest flag: " + flag)
    with zipfile.ZipFile(apk, "r") as z:
        infos = z.infolist()
        if len(infos) > 10_000 or sum(i.file_size for i in infos) > 512 * 1024 * 1024:
            raise ValueError("package exceeds zip inspection bound")
        names = {i.filename for i in infos}
        if len(names) != len(infos) or "classes.dex" not in names:
            raise ValueError("duplicate entries or no application DEX")
        for name in names:
            if name.startswith("/") or "\\" in name or ".." in pathlib.PurePosixPath(name).parts:
                raise ValueError("unsafe APK entry path")
            if RESEARCH_PATH.search(name):
                raise ValueError("research entry is forbidden in a WORK APK")
            if NON_WORK.search(name) or INITIAL_DB.search(name):
                raise ValueError("test/demo marker or preloaded database in APK entries")
            if re.fullmatch(r"classes(?:[2-9]|[1-9]\d+)?\.dex", name):
                if z.getinfo(name).file_size > 64 * 1024 * 1024:
                    raise ValueError("DEX exceeds inspection bound")
                dex=z.read(name)
                if personal_recovery and any(marker in dex for marker in (
                        b"BoundCapabilities", b"WorkBoundAttemptProvider", b"BoundFactClient",
                        b"pair.capabilities.v2", b"pair.begin.v2", b"pair.status.v2", b"gp4-v2-trial-attempt-hmac-v1",
                        b"WorkFunctionalBoundRestoreHost")):
                    raise ValueError("TEST attempt capability entered personal recording DEX")
                if not personal_recovery and b"/PersonalRecovery" in dex:
                    raise ValueError("personal recovery class entered a different WORK mode")
                if b"qa_restore_receipt" in dex:
                    raise ValueError("QA restore receipt table marker is forbidden in WORK DEX")
                for m in DEX_CLASS.finditer(dex):
                    descriptor = m[0].decode("ascii", errors="replace").replace("/", ".")
                    if QA_RECEIPT_CLASS.search(descriptor):
                        raise ValueError("QA restore receipt class is forbidden in WORK DEX")
                    if RESEARCH_PATH.search(descriptor):
                        raise ValueError("research application class is forbidden in WORK DEX")
                    if NON_WORK.search(descriptor):
                        raise ValueError("test/demo application class present in DEX")
    with apk.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    return digest


def main():
    a = argparse.ArgumentParser()
    a.add_argument("component", choices=PACKAGE)
    a.add_argument("apk", type=pathlib.Path)
    a.add_argument("--signer", required=True)
    a.add_argument("--build-tools", type=pathlib.Path, required=True)
    a.add_argument("--functional-bound-qa",action="store_true",help="Require isolated testOnly CORE")
    a.add_argument("--functional-bound-restore-qa",action="store_true",help="Require the isolated V2-only restore surface")
    a.add_argument("--personal-recovery",action="store_true",help="Inspect opt-in ordinary personal recording")
    args = a.parse_args()
    try:
        print(f"PASS {args.component} sha256={check(args.apk, args.component, args.signer, args.build_tools,functional_bound_qa=args.functional_bound_qa,functional_bound_restore_qa=args.functional_bound_restore_qa,personal_recovery=args.personal_recovery)}")
    except (ValueError, OSError, subprocess.SubprocessError, zipfile.BadZipFile) as exc:
        print(f"REJECTED: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
