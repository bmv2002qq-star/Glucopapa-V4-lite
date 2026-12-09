"""Offline policy-only controls. It does not open, generate, or sign with any key."""
import hashlib
import importlib.util
import pathlib
import sys
import tempfile

sys.dont_write_bytecode=True
root=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location("owner_build",root/"tools/build-owner-work-set.py")
b=importlib.util.module_from_spec(spec);spec.loader.exec_module(b)


def rejects(f,text):
    try:f()
    except ValueError as e:assert text in str(e),(str(e),text)
    else:raise AssertionError("Unexpected acceptance")


def main():
    b.no_trial({})
    for name in b.FLAGS:
        rejects(lambda:b.no_trial({name:"true"}),"Trial build flags")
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
