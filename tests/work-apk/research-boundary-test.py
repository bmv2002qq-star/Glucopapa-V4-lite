#!/usr/bin/env python3
"""Focused packaging-policy exercise; does not simulate a signed install."""
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
from zipfile import ZipFile

import check


def verify(entries, expected=None, role="core"):
    with TemporaryDirectory() as d:
        apk = Path(d) / "core.apk"
        with ZipFile(apk, "w") as z:
            for name, payload in entries.items():
                z.writestr(name, payload)
        signer = "1" * 64
        outputs = [
            f"Signer #1 certificate SHA-256 digest: {signer}\nVerified using v2 scheme (APK Signature Scheme v2): true\n",
            f' A: package="org.glukopapa.v4.lite.{role}"\n A: allowBackup(0x01010280)=false\n',
        ]
        try:
            with patch.object(check, "cmd", side_effect=outputs):
                check.check(apk, role, signer, Path(d))
        except ValueError as e:
            assert expected is not None and str(e) == expected, str(e)
        else:
            assert expected is None, f"Expected rejection: {expected}"


clean = b"Lorg/glukopapa/v4/lite/working/WorkCoreActivity;"
verify({"classes.dex": clean})
for module, klass, dex in (
    ("cob", "SyntheticResidual", "classes.dex"),
    ("iob", "SyntheticHistory", "classes2.dex"),
    ("calc", "SyntheticInputGate", "classes10.dex"),
):
    descriptor = f"Lorg/glukopapa/v4/lite/research/{module}/{klass};".encode()
    verify({"classes.dex": clean, dex: clean + b"\0" + descriptor},
           "research application class is forbidden in WORK DEX")
verify({"classes.dex": clean, "assets/research/reference.json": b"{}"},
       "research entry is forbidden in a WORK APK")
verify({"classes.dex": clean, "assets/reference.json": b"{}"})
print("PASS 6 WORK research-boundary cases")

for name,dex in (("QaLedgerBackup","classes.dex"),("QaLedgerRestore$Review","classes2.dex"),
                 ("NativeRestoreReceiptInstrument","classes10.dex"),("NativeRestoreLossInstrument","classes11.dex")):
    descriptor=f"Lorg/glukopapa/v4/lite/working/{name};".encode()
    verify({"classes.dex":clean,dex:clean+b"\0"+descriptor},
           "QA restore receipt class is forbidden in WORK DEX")
verify({"classes.dex":clean,"classes2.dex":b"CREATE TABLE qa_restore_receipt(epoch INTEGER PRIMARY KEY)"},
       "QA restore receipt table marker is forbidden in WORK DEX")
print("PASS 5 QA receipt leakage cases")

# Current test-only M05 -> M06 boundary must stay outside every recording package.
iob_status = b"Lorg/glukopapa/v4/lite/research/calc/SyntheticIobAvailability;"
for role in ("core", "m01", "m02", "m03"):
    verify({"classes.dex": clean}, role=role)
    verify({"classes.dex": clean, "classes2.dex": clean + b"\0" + iob_status},
           "research application class is forbidden in WORK DEX", role)
print("PASS 8 per-role model isolation controls")
