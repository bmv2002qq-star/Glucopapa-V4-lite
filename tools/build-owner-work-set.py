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
import zipfile

sys.dont_write_bytecode=True
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("verify_set",ROOT/"tools/verify-work-set.py")
verify=importlib.util.module_from_spec(spec);spec.loader.exec_module(verify)
source=importlib.util.spec_from_file_location("xdrip_identity",ROOT/"tools/check-installed-xdrip.py")
xdrip=importlib.util.module_from_spec(source);source.loader.exec_module(xdrip)
FLAGS=("WORK_INSTALL_UI_PROBE","WORK_RESTORE_UI_PROBE","WORK_UPDATE_UI_PROBE","WORK_LEDGER_V2_TRIAL","WORK_LEDGER_V2_FUNCTIONAL","WORK_ENTRY_BOUND_TRIAL","WORK_V1_BOUND_PROBE","WORK_FUNCTIONAL_BOUND_QA","WORK_FUNCTIONAL_BOUND_RESTORE_QA","WORK_FUNCTIONAL_FIRST_RESTORE_QA","WORK_PERSONAL_RECOVERY_CORE","WORK_PERSONAL_RECOVERY_ENTRY")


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
    # Component scripts collect source files by directory glob. An "ignored" file
    # in these directories is still a filesystem input, but is not part of HEAD.
    if git("ls-files","--others","--ignored","--exclude-standard","--","core","contracts","modules","tools"):
        raise ValueError("Owner build inputs contain ignored files; use a fresh checkout")
    # Do not trust status when index flags hide locally changed tracked files.
    indexed=git("ls-files","-v","--","core","contracts","modules","tools")
    if not indexed or any(not line.startswith("H ") for line in indexed.splitlines()):
        raise ValueError("Owner build inputs have unsupported Git index flags; use a fresh checkout")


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


def run_builder(args,base_env,bindings,*,functional_core=False,protected_role=None,personal_role=None):
    env=base_env.copy();env.update(bindings)
    for f in FLAGS:env.pop(f,None)
    if functional_core:
        if len(args)!=3 or args[0]!="tools/build-work-pair.sh" or args[2]!="core":
            raise ValueError("Functional profile is restricted to the exact CORE builder")
        env["WORK_LEDGER_V2_FUNCTIONAL"]="true"
    if personal_role is not None:
        if protected_role is not None:
            raise ValueError("Personal recovery cannot combine with protected QA")
        if personal_role=="core" and functional_core and len(args)==3 and args[0]=="tools/build-work-pair.sh" and args[2]=="core":
            env["WORK_PERSONAL_RECOVERY_CORE"]="true"
        elif personal_role in ("m02","m03") and not functional_core and len(args)==3 and args[:2]==["tools/build-work-entry.sh",personal_role]:
            env["WORK_PERSONAL_RECOVERY_ENTRY"]="true"
        else:
            raise ValueError("Unexpected personal recovery build route")
    if protected_role=="core":
        if not functional_core or len(args)!=3 or args[0]!="tools/build-work-pair.sh" or args[2]!="core":
            raise ValueError("Protected recovery fixture is restricted to the exact CORE builder")
        env.update(WORK_FUNCTIONAL_BOUND_QA="true",WORK_FUNCTIONAL_BOUND_RESTORE_QA="true",
                   WORK_FUNCTIONAL_FIRST_RESTORE_QA="true")
    elif protected_role in ("m02","m03"):
        if len(args)!=3 or args[0]!="tools/build-work-entry.sh" or args[1]!=protected_role:
            raise ValueError("Protected attempt build is restricted to the exact recording module")
        env["WORK_ENTRY_BOUND_TRIAL"]="true"
    elif protected_role is not None:raise ValueError("Unknown protected role")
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
    if not 0<before.st_size<=64*1024*1024:
        raise ValueError("Trusted xDrip APK size is outside the supported bound")
    version,signer,name=parser(pinned,tools,"36")
    with pinned.open("rb") as handle:
        sha=hashlib.file_digest(handle,"sha256").hexdigest()
    after=pinned.stat()
    if (before.st_dev,before.st_ino,before.st_size,before.st_mtime_ns,before.st_ctime_ns)!=(
        after.st_dev,after.st_ino,after.st_size,after.st_mtime_ns,after.st_ctime_ns):
        raise ValueError("Trusted xDrip APK changed while checking")
    if type(version) is not int or not 1<=version<=9_007_199_254_740_991 or not isinstance(signer,str) or not verify.gate.SHA.fullmatch(signer) or not isinstance(name,str) or not xdrip.VERSION_NAME.fullmatch(name):
        raise ValueError("Invalid xDrip identity")
    return {"WORK_XDRIP_SIGNER_SHA256":signer,"WORK_XDRIP_VERSION_CODE":str(version),
            "WORK_XDRIP_VERSION_NAME":name,"WORK_XDRIP_APK_SHA256":sha}


def build(config_path,out,credentials_dir=None,alias="glucopapa",trusted_xdrip=None,*,functional_v2_fresh_install=False,protected_recovery_test=False,personal_recovery=False):
    if personal_recovery and protected_recovery_test:raise ValueError("Personal recovery cannot combine with protected QA")
    functional_v2_fresh_install=functional_v2_fresh_install or protected_recovery_test or personal_recovery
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
        if functional_v2_fresh_install:
            # The component builder requires neither APK in its output on entry.
            parent=pathlib.Path(stage)
            core_dir,m01_dir=parent/"core-build",parent/"m01-build"
            core_env={k:v for k,v in pair.items() if not k.startswith("WORK_M01_")}
            core_env["WORK_PEER_SIGNER_SHA256"]=keys["m01"][4]
            m01_env={k:v for k,v in pair.items() if k.startswith("WORK_M01_")}
            m01_env["WORK_PEER_SIGNER_SHA256"]=keys["core"][4]
            run_builder(["tools/build-work-pair.sh",core_dir,"core"],base,core_env,functional_core=True,
                        protected_role="core" if protected_recovery_test else None,
                        personal_role="core" if personal_recovery else None)
            run_builder(["tools/build-work-pair.sh",m01_dir,"m01"],base,m01_env)
            folder.mkdir()
            (core_dir/"core.apk").rename(folder/"core.apk")
            (m01_dir/"m01.apk").rename(folder/"m01.apk")
        else:
            run_builder(["tools/build-work-pair.sh",folder],base,pair)
        for role in ("m02","m03"):
            values={"WORK_CORE_SIGNER_SHA256":keys["core"][4]}
            for setting,value in zip(("KEYSTORE","ALIAS","PASS","VERSION_CODE"),keys[role]):
                values["WORK_ENTRY_"+setting]=value
            run_builder(["tools/build-work-entry.sh",role,folder],base,values,
                        protected_role=role if protected_recovery_test else None,
                        personal_role=role if personal_recovery else None)
        tools=sdk/"build-tools/34.0.0"
        manifest=verify.inspect(folder,expected,tools,functional_v2_fresh_install=functional_v2_fresh_install,
                                protected_recovery_test=protected_recovery_test,personal_recovery=personal_recovery)
        if git("rev-parse","HEAD")!=head:raise ValueError("Source changed while building")
        clean()
        import json
        (folder/"apk-inventory.json").write_text(json.dumps(manifest,sort_keys=True,indent=2)+"\n",encoding="utf-8")
        (folder/"SHA256SUMS").write_text("".join(x["sha256"]+"  "+x["file"]+"\n" for x in manifest["apk"]),encoding="utf-8")
        if dest.exists():raise ValueError("Destination already exists")
        folder.rename(dest)
    print("PASS local technical build and verified owner identities; no publication performed")
    if protected_recovery_test:
        print("Protected recovery: testOnly Android 16 emulator set; not a release or an in-place update.")
    elif personal_recovery:
        print("Personal recovery: exact private fresh-install package only; runtime recovery and upgrade acceptance are separate.")
    elif functional_v2_fresh_install:
        print("Functional V2: clean Android 16 installation only; not an update or data migration.")


def main():
    p=argparse.ArgumentParser()
    p.add_argument("--expected",type=pathlib.Path,required=True)
    p.add_argument("--out",type=pathlib.Path,required=True)
    p.add_argument("--keys-dir",type=pathlib.Path,help="Existing local role.p12 stores; prompt without echo")
    p.add_argument("--alias",default="glucopapa",help="Shared local entry alias for the four separate stores")
    p.add_argument("--trusted-xdrip-apk",type=pathlib.Path,help="An independently trusted APK, not a download or auto-approved installed copy")
    profile=p.add_mutually_exclusive_group()
    profile.add_argument("--functional-v2-fresh-install",action="store_true",
        help="Build the clean Android 16 functional V2 profile only for a fresh installation")
    profile.add_argument("--protected-recovery-test",action="store_true",
        help="Assemble and verify all protected first-restore APKs for an Android 16 emulator; not a release")
    profile.add_argument("--personal-recovery",action="store_true",help="Build the opt-in ordinary private first-empty recovery set")
    args=p.parse_args()
    try:build(args.expected,args.out,args.keys_dir,args.alias,args.trusted_xdrip_apk,
        functional_v2_fresh_install=args.functional_v2_fresh_install,protected_recovery_test=args.protected_recovery_test,personal_recovery=args.personal_recovery)
    except (EOFError,getpass.GetPassWarning,KeyboardInterrupt):
        print("REJECTED: Local password entry cancelled or unavailable",file=sys.stderr);return 1
    except (ValueError,OSError,KeyError,subprocess.SubprocessError,zipfile.BadZipFile) as e:
        print("REJECTED: "+(str(e) if isinstance(e,ValueError) else "Missing local tool/settings or build path"),file=sys.stderr)
        return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
