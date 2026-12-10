"""Offline policy-only controls. It does not open, generate, or sign with any key."""
import hashlib
import importlib.util
import pathlib
import sys
import tempfile
from unittest.mock import patch

sys.dont_write_bytecode=True
root=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location("owner_build",root/"tools/build-owner-work-set.py")
b=importlib.util.module_from_spec(spec);spec.loader.exec_module(b)


def rejects(f,text):
    try:f()
    except ValueError as e:assert text in str(e),(str(e),text)
    else:raise AssertionError("Unexpected acceptance")


def check_source_inventory():
    def fake_status(state="",ignored="",entries="H core/Tracked.java"):
        def invoke(*args):
            if args[0]=="status":return state
            if args[0:3]==("ls-files","--others","--ignored"):
                assert args[-5:]==("--","core","contracts","modules","tools")
                return ignored
            if args[0:2]==("ls-files","-v"):
                assert args[-5:]==("--","core","contracts","modules","tools")
                return entries
            raise AssertionError(args)
        return patch.object(b,"git",side_effect=invoke)
    with fake_status():b.clean()
    with fake_status(state=" M core/Tracked.java"):
        rejects(b.clean,"untouched checkout")
    with fake_status(ignored="core/.local-cache"):
        rejects(b.clean,"contain ignored files")
    for entries in ("","h core/Tracked.java","S core/Tracked.java","s core/Tracked.java"):
        with fake_status(entries=entries):
            rejects(b.clean,"unsupported Git index flags")
    print("PASS owner-build source inventory: reject non-HEAD inputs and concealed index state")


def main():
    check_source_inventory()
    b.no_trial({})
    for name in b.FLAGS:
        rejects(lambda:b.no_trial({name:"true"}),"Trial build flags")
    with patch.object(b.subprocess,"run") as invoke:
        invoke.return_value.returncode=0
        b.run_builder(["tools/build-work-pair.sh","local","core"],{}, {},functional_core=True,personal_role="core")
        assert {x for x in invoke.call_args.kwargs["env"] if x.startswith("WORK_")}=={
            "WORK_LEDGER_V2_FUNCTIONAL","WORK_PERSONAL_RECOVERY_CORE"}
        for role in ("m02","m03"):
            b.run_builder(["tools/build-work-entry.sh",role,"local"],{}, {},personal_role=role)
            assert {x for x in invoke.call_args.kwargs["env"] if x.startswith("WORK_")}=={"WORK_PERSONAL_RECOVERY_ENTRY"}
        rejects(lambda:b.run_builder(["tools/build-work-entry.sh","m01","local"],{},{},personal_role="m01"),
                "Unexpected personal recovery build route")
        rejects(lambda:b.run_builder(["tools/build-work-entry.sh","m02","local"],{},{},personal_role="m02",protected_role="m02"),
                "cannot combine")
    token="a"*40;approved={"purpose":"owner-approved-pins","declaredSourceCommit":token}
    b.mode_and_commit(approved,token)
    rejects(lambda:b.mode_and_commit(dict(approved,purpose="qa-local"),token),"QA pins")
    rejects(lambda:b.mode_and_commit(approved,"b"*40),"Source HEAD")
    rejects(lambda:b.outside(root/"WORKLOG.md",root),"outside the source checkout")
    with tempfile.TemporaryDirectory() as temp:
        p=pathlib.Path(temp)
        assert b.outside(p/"outside",root,False)==p.resolve()/"outside"
        symlink=p/"inside-link";symlink.symlink_to(root/"WORKLOG.md")
        rejects(lambda:b.outside(symlink,root),"outside the source checkout")
    class Terminal:
        def isatty(self):return True
    class NotTerminal:
        def isatty(self):return False
    with tempfile.TemporaryDirectory() as temp:
        folder=pathlib.Path(temp)
        asked=[]
        def hidden(prompt):
            asked.append(prompt)
            return "fixture-secret"
        rejects(lambda:b.prompt_credentials(folder,"glucopapa",NotTerminal(),hidden),"local terminal")
        rejects(lambda:b.prompt_credentials(folder,"glucopapa",Terminal(),hidden),"existing local core.p12")
        assert not asked
        for role in b.verify.ROLES:(folder/(role+".p12")).touch()
        rejected=folder/"m03.p12";rejected.unlink();rejected.symlink_to(folder/"core.p12")
        rejects(lambda:b.prompt_credentials(folder,"glucopapa",Terminal(),hidden),"existing local m03.p12")
        assert not asked
        rejected.unlink();rejected.touch()
        got=b.prompt_credentials(folder,"glucopapa",Terminal(),hidden)
        assert len(asked)==4 and got["V4_CORE_PASS"]=="fixture-secret"
        assert got["V4_M03_KEYSTORE"]==str(folder/"m03.p12")
        assert b.xdrip_bindings(None,folder)=={}
        source=folder/"approved.apk";source.write_bytes(b"synthetic APK fixture; verifier stubbed")
        assert b.xdrip_bindings(source,folder,lambda p,d,sdk:(5,"c"*64,"release-v1"))=={
            "WORK_XDRIP_SIGNER_SHA256":"c"*64,"WORK_XDRIP_VERSION_CODE":"5","WORK_XDRIP_VERSION_NAME":"release-v1",
            "WORK_XDRIP_APK_SHA256":hashlib.sha256(source.read_bytes()).hexdigest()}
        rejects(lambda:b.xdrip_bindings(source,folder,lambda p,d,sdk:(0,"d"*64,"release-v1")),"Invalid xDrip identity")
        def replaced(p,d,sdk):
            p.write_bytes(b"changed")
            return 5,"e"*64,"release-v1"
        rejects(lambda:b.xdrip_bindings(source,folder,replaced),"changed while checking")
    rejects(lambda:b.owner_keys(approved,{},pathlib.Path("/unused")),"Missing local signing settings")
    print("PASS owner-build preflight: forbidden trial flags, QA purpose, wrong source, in-repo path, symlink and absent credentials; hidden interactive flow; no xDrip trust on omission or changed APK")


if __name__=="__main__":
    main()
