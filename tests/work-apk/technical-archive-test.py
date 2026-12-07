"""Recheck the real delivered QA ZIP and independently reject altered containers."""
import hashlib
import importlib.util
import pathlib
import stat
import sys
import tempfile
import warnings
import zipfile

sys.dont_write_bytecode=True
root=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location("archive_gate",root/"tools/verify-technical-archive.py")
g=importlib.util.module_from_spec(spec);spec.loader.exec_module(g)
p=pathlib.Path(sys.argv[1])
pin=sys.argv[2]
assert g.verify(p,pin)["apkCount"]==4

def reject(path,digest,reason):
    try:g.verify(path,digest)
    except ValueError as e:assert reason in str(e),str(e)
    else:raise AssertionError("Invalid archive accepted")

reject(p,"0"*64,"Archive digest differs")
with zipfile.ZipFile(p) as original:
    entries=[(n,original.read(n)) for n in original.namelist()]
with tempfile.TemporaryDirectory() as tmp:
    q=pathlib.Path(tmp)/"with-mutation.zip"
    cases=[
        (entries+[("unexpected.apk",b"x")],"ZIP entries"),
        (entries+[("m01.apk",b"x")],"ZIP entries"),
        ([(n, b"not a valid list" if n=="SHA256SUMS" else b) for n,b in entries],"Checksum list"),
        ([(n, b[:-1]+bytes([b[-1]^1]) if n=="m02.apk" else b) for n,b in entries],"APK bytes differ"),
        ([(n,b[:-1] if n=="m03.apk" else b) for n,b in entries],"APK size differs"),
        (entries,"Unsupported ZIP entry"),
    ]
    for i,(files,reason) in enumerate(cases):
        with zipfile.ZipFile(q,"w",compression=zipfile.ZIP_DEFLATED) as z,warnings.catch_warnings():
            warnings.simplefilter("ignore",UserWarning)
            for n,b in files:
                if i==5 and n=="m01.apk":
                    meta=zipfile.ZipInfo(n);meta.create_system=3;meta.external_attr=(stat.S_IFLNK|0o777)<<16
                    z.writestr(meta,b)
                else:z.writestr(n,b)
        reject(q,hashlib.sha256(q.read_bytes()).hexdigest(),reason)
print("PASS delivered 4-APK ZIP verified without extraction; seven rejected integrity or container changes")
