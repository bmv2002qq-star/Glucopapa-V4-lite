"""Targeted local check of the actual journal index and fractional UTC normalization."""
import sqlite3
from pathlib import Path

schema = Path(__file__).resolve().parents[2] / "core/working/assets/v4-working-ledger-v1.sql"
with sqlite3.connect(":memory:") as db:
    db.execute("PRAGMA foreign_keys=ON")
    for stmt in schema.read_text().split("-- @statement"):
        db.execute(stmt)
    db.execute("INSERT INTO core_profile VALUES('a',0,0),('b',0,0)")
    start = "2026-01-01T00:00:00.000000000Z"
    end = "2026-01-01T00:00:01.000000000Z"
    times = ["2026-01-01T00:00:01Z", "2026-01-01T00:00:00.900Z", "2026-01-01T00:00:00Z",
             "2026-01-01T00:00:00.000000001Z", "2026-01-01T00:00:00.001Z"]
    def add(p, revision, time):
        db.execute("""INSERT INTO core_fact(profile_id,fact_id,owner,kind,request_id,request_digest,epoch,revision,
                   occurred_at_utc,confirmed_at_utc,payload) VALUES(?,?,'M02','MEAL',?,?,0,?,?,?,?)""",
                   (p, str(revision).zfill(36),str(revision),"a"*64,revision,time,time,b"test"))
    for j,t in enumerate(times,1):
        add("a",j,t)
    add("b",1,times[2])
    sql = ("SELECT occurred_at_utc,fact_id FROM core_fact WHERE profile_id=? "
           "AND occurred_order_utc>=? AND occurred_order_utc<? ORDER BY occurred_order_utc,fact_id LIMIT ?")
    rows = db.execute(sql,("a",start,end,50)).fetchall()
    assert [r[0] for r in rows] == [times[2],times[3],times[4],times[1]], rows
    assert db.execute(sql,("b",start,end,50)).fetchall() == [(times[2],"1".zfill(36))]
    query_plan = db.execute("EXPLAIN QUERY PLAN "+sql,("a",start,end,2)).fetchall()
    assert any("core_fact_period" in str(step) for step in query_plan),query_plan
    assert not any("TEMP B-TREE" in str(step) for step in query_plan),query_plan
print("PASS: nanosecond ordering, half-open interval, profile isolation, indexed range without temporary sort")
