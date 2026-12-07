"""Offline policy-only controls. It does not open, generate, or sign with any key."""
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
    rejects(lambda:b.owner_keys(approved,{},pathlib.Path("/unused")),"Missing local signing settings")
    print("PASS owner-build preflight: forbidden trial flags, QA purpose, wrong source, in-repo path, symlink and absent credentials")


if __name__=="__main__":
    main()
