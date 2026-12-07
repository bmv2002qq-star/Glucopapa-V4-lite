#!/usr/bin/env python3
"""Local owner-only build. No network, key generation, signing-service upload or release publication."""
import argparse
import getpass
import hashlib
import importlib.util
import os
import pathlib
import subprocess
import sys
import tempfile
import warnings

sys.dont_write_bytecode=True
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("verify_set",ROOT/"tools/verify-work-set.py")
verify=importlib.util.module_from_spec(spec);spec.loader.exec_module(verify)
source=importlib.util.spec_from_file_location("xdrip_identity",ROOT/"tools/check-installed-xdrip.py")
xdrip=importlib.util.module_from_spec(source);source.loader.exec_module(xdrip)
FLAGS=("WORK_INSTALL_UI_PROBE","WORK_RESTORE_UI_PROBE","WORK_UPDATE_UI_PROBE","WORK_LEDGER_V2_TRIAL","WORK_LEDGER_V2_FUNCTIONAL","WORK_ENTRY_BOUND_TRIAL","WORK_V1_BOUND_PROBE")


def outside(path,root,exist=True):
    resolved=path.resolve(strict=exist)
    if resolved.is_relative_to(root):
        raise ValueError("Expected a path outside the source checkout")
    return resolved


def git(*args):
    return subprocess.check_output(["git",*args],cwd=ROOT,text=True,timeout=30).strip()


def mode_and_commit(config,head):
    if config["purpose"]!="owner-approved-pins":
        raise ValueError("QA pins cannot authorize an owner build")
    if config["declaredSourceCommit"]!=head:
        raise ValueError("Source HEAD differs from the approved full commit")


def clean():
    if git("status","--porcelain","--untracked-files=normal"):
        raise ValueError("Owner build needs an untouched checkout")


def no_trial(env):
    if any(env.get(k,"false") not in ("","false") for k in FLAGS):
        raise ValueError("Trial build flags cannot be enabled")


def owner_keys(expected,env,java):
    store={}
    for role in verify.ROLES:
        base="V4_"+role.upper()
        if not all(env.get(base+suffix) for suffix in ("_KEYSTORE","_ALIAS","_PASS")):
            raise ValueError("Missing local signing settings for "+role)
        path=outside(pathlib.Path(env[base+"_KEYSTORE"]),ROOT)
        if not path.is_file():raise ValueError("Expected a local keystore for "+role)
        alias=env[base+"_ALIAS"]
        cert_env={k:env[k] for k in ("PATH","HOME","LANG","LC_ALL") if k in env}
        cert_env[base+"_PASS"]=env[base+"_PASS"]
        certificate=subprocess.run([str(java/"bin/keytool"),"-exportcert","-keystore",str(path),
            "-storepass:env",base+"_PASS","-alias",alias],env=cert_env,check=False,capture_output=True,timeout=30)
        if certificate.returncode or not certificate.stdout:raise ValueError("Could not verify local certificate for "+role)
        sha=hashlib.sha256(certificate.stdout).hexdigest()
        item=expected["components"][role]
        if sha!=item["certificateSha256"]:raise ValueError("Unexpected owner certificate for "+role)
        store[role]=(str(path),alias,env[base+"_PASS"],str(item["versionCode"]),sha)
    if len({entry[0] for entry in store.values()})!=len(verify.ROLES):
        raise ValueError("Use a distinct local key file for each component")
    return store


def run_builder(args,base_env,bindings):
    env=base_env.copy();env.update(bindings)
    for f in FLAGS:env.pop(f,None)
    env["PYTHONDONTWRITEBYTECODE"]="1"
    p=subprocess.run(["bash",str(ROOT/args[0]),*map(str,args[1:])],cwd=ROOT,env=env,
        capture_output=True,check=False,timeout=240)
    if p.returncode:raise ValueError("A local component failed to build or sign")


def prompt_credentials(folder,alias,terminal=None,reader=None):
    terminal=sys.stdin if terminal is None else terminal
    reader=getpass.getpass if reader is None else reader
    if not terminal.isatty():raise ValueError("Interactive signing needs a local terminal")
    if not alias or len(alias)>128 or alias.startswith("-") or any(ord(c)<32 for c in alias):
        raise ValueError("Invalid local key alias")
    folder=outside(folder,ROOT)
    if not folder.is_dir():raise ValueError("Expected a local keystore directory")
    files={}
    for role in verify.ROLES:
        path=folder/(role+".p12")
        if path.is_symlink() or not path.is_file():raise ValueError("Expected an existing local "+role+".p12")
        files[role]=outside(path,ROOT)
    credentials={}
    for role,path in files.items():
        with warnings.catch_warnings():
            warnings.simplefilter("error",getpass.GetPassWarning)
            password=reader("Пароль хранилища "+role.upper()+": ")
        if not password or "\0" in password:raise ValueError("Missing local signing password")
        prefix="V4_"+role.upper()
        credentials.update({prefix+"_KEYSTORE":str(path),prefix+"_ALIAS":alias,prefix+"_PASS":password})
    return credentials


def xdrip_bindings(path,tools,verify_apk=None):
    if path is None:return {}
    parser=xdrip.read_apk if verify_apk is None else verify_apk
    pinned=outside(path,ROOT)
    if not pinned.is_file() or pinned.suffix.lower()!=".apk":
        raise ValueError("Expected the independently trusted local xDrip APK")
    before=pinned.stat()
    version,signer=parser(pinned,tools,"36")
    after=pinned.stat()
    if (before.st_dev,before.st_ino,before.st_size,before.st_mtime_ns,before.st_ctime_ns)!=(
        after.st_dev,after.st_ino,after.st_size,after.st_mtime_ns,after.st_ctime_ns):
        raise ValueError("Trusted xDrip APK changed while checking")
    if type(version) is not int or not 1<=version<=9_007_199_254_740_991 or not isinstance(signer,str) or not verify.gate.SHA.fullmatch(signer):
        raise ValueError("Invalid xDrip identity")
    return {"WORK_XDRIP_SIGNER_SHA256":signer,"WORK_XDRIP_VERSION_CODE":str(version)}


def build(config_path,out,credentials_dir=None,alias="glucopapa",trusted_xdrip=None):
    no_trial(os.environ)
    expected=verify.config(outside(config_path,ROOT))
    head=git("rev-parse","HEAD")
    mode_and_commit(expected,head);clean()
    dest=outside(out,ROOT,False)
    if dest.exists() or not dest.parent.is_dir():
        raise ValueError("Destination must be new with an existing parent")
    java=pathlib.Path(os.environ["JAVA_HOME"]);sdk=pathlib.Path(os.environ["ANDROID_SDK_ROOT"])
    bindings=xdrip_bindings(trusted_xdrip,sdk/"build-tools/34.0.0")
    credentials=os.environ if credentials_dir is None else dict(os.environ,**prompt_credentials(credentials_dir,alias))
    keys=owner_keys(expected,credentials,java)
    if credentials_dir is not None:credentials.clear()
    # Pass only a minimal set of environment values to builders, never another module's secrets.
    base={k:os.environ[k] for k in ("PATH","HOME","LANG","LC_ALL","TMPDIR","JAVA_HOME","ANDROID_SDK_ROOT") if k in os.environ}
    pair={"WORK_M02_SIGNER_SHA256":keys["m02"][4],"WORK_M03_SIGNER_SHA256":keys["m03"][4],**bindings}
    for role in ("core","m01"):
        for setting,value in zip(("KEYSTORE","ALIAS","PASS","VERSION_CODE"),keys[role]):
            pair["WORK_"+role.upper()+"_"+setting]=value
    with tempfile.TemporaryDirectory(prefix=".v4-owner-stage-",dir=dest.parent) as stage:
        folder=pathlib.Path(stage)/"bundle"
        run_builder(["tools/build-work-pair.sh",folder],base,pair)
        for role in ("m02","m03"):
            values={"WORK_CORE_SIGNER_SHA256":keys["core"][4]}
            for setting,value in zip(("KEYSTORE","ALIAS","PASS","VERSION_CODE"),keys[role]):
                values["WORK_ENTRY_"+setting]=value
            run_builder(["tools/build-work-entry.sh",role,folder],base,values)
        manifest=verify.inspect(folder,expected,sdk/"build-tools/34.0.0")
        if git("rev-parse","HEAD")!=head:raise ValueError("Source changed while building")
        clean()
        import json
        (folder/"apk-inventory.json").write_text(json.dumps(manifest,sort_keys=True,indent=2)+"\n",encoding="utf-8")
        (folder/"SHA256SUMS").write_text("".join(x["sha256"]+"  "+x["file"]+"\n" for x in manifest["apk"]),encoding="utf-8")
        if dest.exists():raise ValueError("Destination already exists")
        folder.rename(dest)
    print("PASS local technical build and verified owner identities; no publication performed")


def main():
    p=argparse.ArgumentParser()
    p.add_argument("--expected",type=pathlib.Path,required=True)
    p.add_argument("--out",type=pathlib.Path,required=True)
    p.add_argument("--keys-dir",type=pathlib.Path,help="Existing local role.p12 stores; prompt without echo")
    p.add_argument("--alias",default="glucopapa",help="Shared local entry alias for the four separate stores")
    p.add_argument("--trusted-xdrip-apk",type=pathlib.Path,help="An independently trusted APK, not a download or auto-approved installed copy")
    args=p.parse_args()
    try:build(args.expected,args.out,args.keys_dir,args.alias,args.trusted_xdrip_apk)
    except (EOFError,getpass.GetPassWarning,KeyboardInterrupt):
        print("REJECTED: Local password entry cancelled or unavailable",file=sys.stderr);return 1
    except (ValueError,OSError,KeyError,subprocess.SubprocessError) as e:
        print("REJECTED: "+(str(e) if isinstance(e,ValueError) else "Missing local tool/settings or build path"),file=sys.stderr)
        return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
