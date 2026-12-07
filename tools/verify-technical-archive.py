#!/usr/bin/env python3
"""Check a delivered V4 Lite technical ZIP without extracting or installing it."""
import argparse
import hashlib
import importlib.util
import json
import pathlib
import stat
import sys
import zipfile

sys.dont_write_bytecode=True
spec=importlib.util.spec_from_file_location("installed_gate",pathlib.Path(__file__).with_name("check-installed-work-set.py"))
gate=importlib.util.module_from_spec(spec);spec.loader.exec_module(gate)
AUX={"START_HERE_RU.txt":16*1024,"apk-inventory.json":32*1024,"SHA256SUMS":1024}
FILENAMES={r+".apk" for r in gate.ROLES}|AUX.keys()
MAX_ZIP=132*1024*1024


def verify(path,expected):
    if not gate.SHA.fullmatch(expected):raise ValueError("An independent archive SHA-256 is required")
    if not path.is_file() or path.is_symlink():raise ValueError("Expected a regular ZIP file")
    with path.open("rb") as file:
        if not 1<=file.seek(0,2)<=MAX_ZIP:raise ValueError("ZIP size exceeds verification limit")
        file.seek(0)
        if hashlib.file_digest(file,"sha256").hexdigest()!=expected:
            raise ValueError("Archive digest differs")
        file.seek(0)
        with zipfile.ZipFile(file) as z:
            members=z.infolist()
            if len(members)!=len(FILENAMES) or {i.filename for i in members}!=FILENAMES:
                raise ValueError("Unexpected, missing or duplicated ZIP entries")
            for i in members:
                mode=stat.S_IFMT(i.external_attr>>16)
                if (i.orig_filename!=i.filename or mode not in (0,stat.S_IFREG)
                        or i.flag_bits&1 or i.compress_type not in (zipfile.ZIP_DEFLATED,zipfile.ZIP_STORED)
                        or not 1<=i.file_size<=AUX.get(i.filename,gate.MAX_APK_BYTES)):
                    raise ValueError("Unsupported ZIP entry or size")
            commit,entries=gate.parse_inventory(z.read("apk-inventory.json").decode("utf-8"),True)
            expected_lines={f"{row['sha256']}  {row['file']}" for row in entries.values()}
            actual_lines=z.read("SHA256SUMS").decode("ascii").splitlines()
            if len(actual_lines)!=len(expected_lines) or set(actual_lines)!=expected_lines:
                raise ValueError("Checksum list disagrees with inventory")
            z.read("START_HERE_RU.txt").decode("utf-8")
            for role,row in entries.items():
                info=z.getinfo(row["file"])
                if info.file_size!=row["bytes"]:raise ValueError("APK size differs: "+role)
                with z.open(info) as apk:
                    if hashlib.file_digest(apk,"sha256").hexdigest()!=row["sha256"]:
                        raise ValueError("APK bytes differ: "+role)
        file.seek(0)
        if hashlib.file_digest(file,"sha256").hexdigest()!=expected:
            raise ValueError("Archive changed during verification")
    return {"scope":"TECHNICAL_ZIP_BYTES_ONLY","declaredSourceCommit":commit,"sha256":expected,"apkCount":len(entries)}


def main():
    p=argparse.ArgumentParser();p.add_argument("archive",type=pathlib.Path);p.add_argument("--sha256",required=True)
    args=p.parse_args()
    try:print(json.dumps(verify(args.archive,args.sha256),sort_keys=True))
    except (ValueError,RuntimeError,OSError,zipfile.BadZipFile) as error:
        print("REJECTED: "+str(error),file=sys.stderr);return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
