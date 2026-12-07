"""Exact nonempty restoration oracle. Only for invented facts on the isolated runner."""
import argparse
import pathlib
import sqlite3
import subprocess


def pipe(command, mode, payload):
    return subprocess.run([*command, mode], input=payload, capture_output=True, check=True, timeout=30).stdout


def read(payload):
    with sqlite3.connect(":memory:") as db:
        db.deserialize(payload)
        db.execute("PRAGMA trusted_schema=OFF")
        owners=db.execute("SELECT profile_id,epoch,revision FROM core_profile").fetchall()
        assert len(owners)==1 and owners[0][0]=="local-owner", "Unexpected fixture profile"
        facts=db.execute("""SELECT fact_id,owner,kind,request_id,request_digest,epoch,revision,
            occurred_at_utc,confirmed_at_utc,meal_fact_id,payload
            FROM core_fact ORDER BY revision""").fetchall()
    return owners[0],facts


def compare(origin, destination):
    a,source=origin;b,restored=destination
    assert len(source)==len(restored)==2, "Expected exactly two fixture facts"
    assert a[2]==b[2]==2 and a[1]==0 and b[1]==1, "Restored head/epoch mismatch"
    assert source==restored, "Restored facts or original receipt fields changed"
    meal, injection=source
    assert (meal[1],meal[2],meal[5],meal[6])==("M02","MEAL",0,1), "Invalid meal fixture"
    assert (injection[1],injection[2],injection[5],injection[6])==("M03","INJECTION",0,2), "Invalid injection fixture"
    assert meal[9] is None and injection[9]==meal[0], "Linked fact missing"
    assert all(len(row[4])==64 for row in source), "Missing request digest"


def main():
    p=argparse.ArgumentParser()
    p.add_argument("a",type=pathlib.Path);p.add_argument("b",type=pathlib.Path)
    p.add_argument("--classes",required=True);p.add_argument("--java",default="java")
    args=p.parse_args()
    command=[args.java,"-cp",args.classes,"org.glukopapa.v4.lite.working.FixtureArchivePipe"]
    for item in [args.a,args.b]:
        assert item.stat().st_size<=16*1024*1024+62, "Archive exceeds fixture bound"
    compare(read(pipe(command,"unpack",args.a.read_bytes())),
            read(pipe(command,"unpack",args.b.read_bytes())))
    print("PASS original fact IDs, request identity, links, times, payloads and archived epochs are identical; live epoch advanced")


if __name__=="__main__":
    main()
