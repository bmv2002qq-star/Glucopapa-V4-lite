#!/usr/bin/env python3
"""File-only compatibility gate. No signing, installation, keys or journal access."""
import argparse
import contextlib
import io
import hashlib
import pathlib
import posixpath
import re
import runpy
import subprocess
import sys
import tempfile
import zipfile

CORE = "org.glukopapa.v4.lite.core"
CERT_TOKEN = re.compile(r"[a-f0-9]{64}")
HERE = pathlib.Path(__file__).resolve().parent
PAYLOAD = runpy.run_path(str(HERE / "verify-signed-core-payload.py"))

def require(ok, reason):
    if not ok:
        raise ValueError(reason)

def checked_digest(value):
    require(CERT_TOKEN.fullmatch(value) and value != "0"*64, "Invalid independent approval digest")
    return value

def digest(path):
    require(path.is_file() and 0 < path.stat().st_size <= PAYLOAD["LIMIT"], "Invalid APK input")
    with path.open("rb") as inp:
        hashed=hashlib.sha256()
        for block in iter(lambda:inp.read(1024*1024),b""):
            hashed.update(block)
        return hashed.hexdigest()

def output(args, label):
    run = subprocess.run(args, text=True, capture_output=True, timeout=30)
    require(run.returncode == 0, label)
    return run.stdout

def manifest(app, aapt2, label):
    out = output([aapt2, "dump", "badging", str(app)], label+" manifest unreadable")
    ids = re.findall(r"(?m)^package: name='([^']+)' versionCode='([0-9]+)'", out)
    require(len(ids) == 1 and ids[0][0] == CORE, label+" is not the unified CORE package")
    xml = output([aapt2, "dump", "xmltree", str(app), "--file", "AndroidManifest.xml"],
                 label+" manifest unreadable")
    require(not re.search(r"(?m)^\s*A:.*(?:android:|/apk/res/android:)\b(?:debuggable|testOnly)\b", xml)
            and not re.search(r"(?m)^\s*A: split(?:\([^\n]*?\))?=", xml),
            label+" must be an ordinary base APK")
    return int(ids[0][1]), xml

def baseline_certificate(apk, apksigner, pin):
    out = output([apksigner, "verify", "--min-sdk-version", "36", "--max-sdk-version", "36",
                  "--verbose", "--print-certs", str(apk)], "Baseline signature invalid on Android 16")
    certs = re.findall(r"(?m)^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})$", out)
    require(certs == [pin], "Baseline certificate differs from the independently approved current signer")
    require(re.search(r"(?m)^Verified using v3 scheme .*: true$", out), "Baseline v3 signature not verified")

MODULE_SPKI = "assets/plan-summary-owner.der"
MODULE_DESCRIPTOR = "Lorg/glukopapa/v4/lite/working/PlanSummaryStore;"
MODULE_ARCHIVE_MEMBER = re.compile(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex")
MODULE_MATERIAL_SUFFIXES = (".der", ".pem", ".p12", ".pfx", ".jks", ".keystore", ".gpmodule")

def module_pin_in_key_method(disassembly, pin):
    methods=re.findall(r"(?m)^.*\|\[[0-9a-fA-F]+\]\s+([^\r\n]+)$", disassembly)
    blocks=re.split(r"(?m)^.*\|\[[0-9a-fA-F]+\]\s+[^\r\n]+$", disassembly)
    key=[block for signature,block in zip(methods,blocks[1:]) if re.search(
        r"(?:org\.glukopapa\.v4\.lite\.working\.PlanSummaryStore|"+re.escape(MODULE_DESCRIPTOR)+r")\.key(?=[:(])",signature)]
    return len(key)==1 and bool(re.search(r'(?m)\bconst-string(?:/jumbo)?\s+v\d+,\s+"'+pin+r'"(?:\s|$)',key[0]))

def module_material(apk, approved_pin, dexdump):
    with zipfile.ZipFile(apk) as z:
        entries=z.infolist()
        assets=[entry for entry in entries if entry.filename.lower().endswith(MODULE_MATERIAL_SUFFIXES)]
        require([entry.filename for entry in assets] == [MODULE_SPKI],
                "Expected only the approved module public key; unexpected key or fixture material")
        require(0 < assets[0].file_size < 1024,"Invalid embedded module public key length")
        der=z.read(assets[0])
        require(hashlib.sha256(der).hexdigest()==approved_pin,
                "Embedded module public key fingerprint differs from the independently approved value")
        with tempfile.TemporaryDirectory(prefix="gp4-module-pin-") as d:
            temp=pathlib.Path(d)
            public=temp/"module.der"
            public.write_bytes(der)
            # Reuse canonical RSA-2048 SPKI validation; private key material is not accepted.
            run=subprocess.run([sys.executable,str(HERE/"stage-plan-summary-public-key.py"),str(public),
                approved_pin,str(temp/"verified.der")],capture_output=True,timeout=15)
            require(run.returncode==0,"Embedded module key is not canonical RSA-2048 public SPKI")
            matched=0
            for entry in entries:
                if not MODULE_ARCHIVE_MEMBER.fullmatch(entry.filename):continue
                require(0 < entry.file_size <= PAYLOAD["LIMIT"],"Invalid DEX input")
                part=temp/"code.dex"
                part.write_bytes(z.read(entry))
                if MODULE_DESCRIPTOR.encode() not in part.read_bytes():continue
                disassembly=output([dexdump,"-d",str(part)],"Module key runtime code unreadable")
                if module_pin_in_key_method(disassembly,approved_pin):matched+=1
            require(matched==1,"Compiled module key function does not contain the independently approved pin")

REFERENCE_MEMBER = "assets/reference-catalog.json"
REFERENCE_LIMIT = 4 * 1024 * 1024

def reference_material(apk, approved_digest=None):
    with zipfile.ZipFile(apk) as z:
        entries = [item for item in z.infolist() if
                   posixpath.normpath(item.filename.replace("\\", "/")).lstrip("/").lower() == REFERENCE_MEMBER]
        if approved_digest is None:
            require(not entries, "Bundled reference catalogue has no independent approval")
            return
        approved = checked_digest(approved_digest)
        require(len(entries) == 1 and entries[0].filename == REFERENCE_MEMBER,
                "Expected exactly one canonical reference catalogue")
        require(0 < entries[0].file_size <= REFERENCE_LIMIT, "Reference catalogue size outside limit")
        with z.open(entries[0]) as asset:
            raw = asset.read(REFERENCE_LIMIT + 1)
        require(len(raw) == entries[0].file_size and hashlib.sha256(raw).hexdigest() == approved,
                "Bundled reference catalogue differs from independent approval")

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apksigner",required=True)
    parser.add_argument("--aapt2",required=True)
    parser.add_argument("--baseline",type=pathlib.Path,required=True)
    parser.add_argument("--baseline-sha256",required=True)
    parser.add_argument("--baseline-version",type=int,required=True)
    parser.add_argument("--unsigned",type=pathlib.Path,required=True)
    parser.add_argument("--unsigned-sha256",required=True)
    parser.add_argument("--candidate",type=pathlib.Path,required=True)
    parser.add_argument("--candidate-version",type=int,required=True)
    parser.add_argument("--approved-cert",required=True)
    parser.add_argument("--approved-reference-catalog-sha256",
                        help="Require this exact reference asset; when omitted, an embedded catalogue is refused")
    parser.add_argument("--require-restore",action="store_true")
    parser.add_argument("--approved-module-spki-sha256",help="Require this exact embedded module public key and compiled verification pin")
    parser.add_argument("--dexdump",help="Android build-tools dexdump; required with --approved-module-spki-sha256")
    a=parser.parse_args()
    require(bool(a.approved_module_spki_sha256)==bool(a.dexdump),"Module preflight requires both the independent SPKI pin and dexdump")
    oldpin=checked_digest(a.baseline_sha256)
    newpin=checked_digest(a.unsigned_sha256)
    signer=checked_digest(a.approved_cert)
    require(digest(a.baseline)==oldpin, "Baseline SHA-256 differs from the independently approved installed APK")
    require(digest(a.unsigned)==newpin, "Unsigned candidate SHA-256 differs from the independently approved payload")
    baseline_certificate(a.baseline,a.apksigner,signer)
    old,_=manifest(a.baseline,a.aapt2,"Baseline")
    version,xml=manifest(a.candidate,a.aapt2,"Candidate")
    require(old==a.baseline_version and version==a.candidate_version, "APK version differs from the approved transition")
    require(version>old, "Candidate version must be strictly greater than the installed version")
    expected_restore="org.glukopapa.v4.lite.standaloneOwnerRestore"
    host="org.glukopapa.v4.lite.working.WorkStandaloneOwnerRestoreActivity"
    if a.require_restore or expected_restore in xml or host in xml:
        require(expected_restore in xml and expected_restore+"Cert" in xml and ("sha256:"+signer) in xml
                and host in xml, "Standalone restore signer pin or host differs from the approved transition")
        activity_blocks=re.split(r"(?m)^\s*E: ",xml)
        matching=[block for block in activity_blocks if block.startswith("activity ") and host in block]
        require(len(matching)==1 and re.search(r"(?m)^\s*A:[^\n]*:exported\([^)]*\)=false\s*$", matching[0]),
                "Standalone restore Activity is not explicitly nonexported")
    with contextlib.redirect_stdout(io.StringIO()):
        PAYLOAD["main"](["verify",a.apksigner,str(a.unsigned),str(a.candidate),newpin,signer])
    reference_material(a.unsigned, a.approved_reference_catalog_sha256)
    if a.approved_module_spki_sha256:
        # The complete payload equality check above binds this unsigned result to the signed APK.
        module_material(a.unsigned,checked_digest(a.approved_module_spki_sha256),a.dexdump)
        print("V4 EMBEDDED MODULE SPKI AND COMPILED PIN PASS")
    print("V4 SIGNED CORE UPGRADE FILE PREFLIGHT PASS",old,version,digest(a.candidate))

if __name__=="__main__":
    try:
        main()
    except (ValueError, OSError, RuntimeError, zipfile.BadZipFile, subprocess.SubprocessError) as exc:
        sys.exit(str(exc))
