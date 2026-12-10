"""Read-only preflight: synthetic transport, no device or credentials."""
import hashlib
import importlib.util
import pathlib
import sys

sys.dont_write_bytecode=True
root=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location("gate",root/"tools/check-installed-work-set.py")
gate=importlib.util.module_from_spec(spec);spec.loader.exec_module(gate)
data={role:role.encode() for role in gate.ROLES}
paths={role:"/data/app/~~fake/"+pkg+"-local/base.apk" for role,pkg in gate.ROLES.items()}
by_pkg={pkg:role for role,pkg in gate.ROLES.items()}
by_path={path:role for role,path in paths.items()}
entries={role:{"bytes":len(value),"sha256":hashlib.sha256(value).hexdigest()}
         for role,value in data.items()}

def exercise(mode,expected=None):
    checks=0
    pulls=[]
    located={}
    def device(*cmd,timeout=30):
        nonlocal checks
        if cmd==("shell","am","get-current-user"):
            checks+=1
            return "11" if (mode=="switch early" and checks==3 or mode=="switch late" and checks==10) else "10"
        if cmd[:5]==("shell","pm","path","--user","10"):
            role=by_pkg[cmd[5]]
            located[role]=located.get(role,0)+1
            path=paths[role]
            if mode=="path changed" and role=="m03" and located[role]>1:path=path.replace("-local","-replacement")
            return "package:"+path
        if cmd[:4]==("shell","stat","-c","%s"):
            role=by_path[cmd[4]]
            return str(len(data[role])+(mode=="size changed" and role=="m02" and located[role]>1))
        if cmd[0]=="pull":
            role=by_path[cmd[1]];pulls.append(role)
            pathlib.Path(cmd[2]).write_bytes(b"bad" if mode=="byte mismatch" and role=="m02" else data[role])
            return ""
        raise AssertionError("Unexpected command")
    try:gate.compare_installed(device,entries)
    except ValueError as e:
        assert expected and expected in str(e),str(e)
    else:assert expected is None
    if mode=="switch early":assert pulls==["core"]
    if mode=="ok":assert pulls==list(gate.ROLES) and checks==10

exercise("ok")
exercise("switch early","Active Android user changed")
exercise("switch late","Active Android user changed")
exercise("path changed","Package changed during verification: m03")
exercise("size changed","Package changed during verification: m02")
exercise("byte mismatch","Installed bytes differ: m02")
print("PASS six device transport cases: identical bytes, stable Android user, paths and sizes")


import json
rows=[dict(entries[role],role=role,packageName=package,file=role+".apk",versionCode=2,
           versionName="0.1.2",certificateSha256=f"{i:064x}")
      for i,(role,package) in enumerate(gate.ROLES.items(),1)]
fixture={"schema":"glucopapa-v4-lite-apk-inventory-v1","scope":"technical-identity-only",
         "purpose":"owner-approved-pins","declaredSourceCommit":"a"*40,"apk":rows}
gate.parse_inventory(json.dumps(fixture),False)
fixture["scope"]="personal-recovery-package-identity"
try:gate.parse_inventory(json.dumps(fixture),False)
except ValueError as e:assert "separately verified inventory" in str(e)
else:raise AssertionError("Ordinary installed-set checker accepted personal recovery inventory")
print("PASS ordinary installed-set verification rejects the opt-in personal recovery inventory")
