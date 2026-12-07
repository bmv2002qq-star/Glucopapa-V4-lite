#!/usr/bin/env python3
"""Local owner-only build. No network, key generation, signing-service upload or release publication."""
import argparse
import hashlib
import importlib.util
import os
import pathlib
import subprocess
import sys
import tempfile

sys.dont_write_bytecode=True
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("verify_set",ROOT/"tools/verify-work-set.py")
verify=importlib.util.module_from_spec(spec);spec.loader.exec_module(verify)
FLAGS=("WORK_INSTALL_UI_PROBE","WORK_RESTORE_UI_PROBE","WORK_UPDATE_UI_PROBE","WORK_LEDGER_V2_TRIAL","WORK_ENTRY_BOUND_TRIAL")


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


def build(config_path,out):
    no_trial(os.environ)
    expected=verify.config(outside(config_path,ROOT))
    head=git("rev-parse","HEAD")
    mode_and_commit(expected,head);clean()
    dest=outside(out,ROOT,False)
    if dest.exists() or not dest.parent.is_dir():
        raise ValueError("Destination must be new with an existing parent")
    java=pathlib.Path(os.environ["JAVA_HOME"]);sdk=pathlib.Path(os.environ["ANDROID_SDK_ROOT"])
    keys=owner_keys(expected,os.environ,java)
    # Pass only a minimal set of environment values to builders, never another module's secrets.
    base={k:os.environ[k] for k in ("PATH","HOME","LANG","LC_ALL","TMPDIR","JAVA_HOME","ANDROID_SDK_ROOT") if k in os.environ}
    pair={"WORK_M02_SIGNER_SHA256":keys["m02"][4],"WORK_M03_SIGNER_SHA256":keys["m03"][4]}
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
    args=p.parse_args()
    try:build(args.expected,args.out)
    except (ValueError,OSError,KeyError,subprocess.SubprocessError) as e:
        print("REJECTED: "+(str(e) if isinstance(e,ValueError) else "Missing local tool/settings or build path"),file=sys.stderr)
        return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
