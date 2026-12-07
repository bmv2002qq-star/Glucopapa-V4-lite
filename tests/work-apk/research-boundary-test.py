#!/usr/bin/env python3
"""Focused packaging-policy exercise; does not simulate a signed install."""
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch
from zipfile import ZipFile

import check


def verify(entries, expected=None):
    with TemporaryDirectory() as d:
        apk = Path(d) / "core.apk"
        with ZipFile(apk, "w") as z:
            for name, payload in entries.items():
                z.writestr(name, payload)
        signer = "1" * 64
        outputs = [
            f"Signer #1 certificate SHA-256 digest: {signer}\nVerified using v2 scheme (APK Signature Scheme v2): true\n",
            ' A: package="org.glukopapa.v4.lite.core"\n A: allowBackup(0x01010280)=false\n',
        ]
        try:
            with patch.object(check, "cmd", side_effect=outputs):
                check.check(apk, "core", signer, Path(d))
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
