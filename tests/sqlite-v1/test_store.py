"""Synthetic transaction reference; not Android code or medical storage."""
import hashlib
import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

SQL = Path(__file__).with_name("schema.sql").read_text()

class Conflict(Exception):
    pass

class UnknownOutcome(Exception):
    pass

def open_db(path):
    conn = sqlite3.connect(path, isolation_level=None)
    conn.execute("PRAGMA foreign_keys=ON")
    return conn

def commit_batch(db, owner, request, epoch, operations, fault=None):
    if owner not in ("synthetic-a","synthetic-b") or not request or not operations:
        raise ValueError("Synthetic fixture only")
    if len({row[0] for row in operations}) != len(operations):
        raise ValueError("Duplicate fact in batch")
    digest = hashlib.sha256(json.dumps(operations,ensure_ascii=False,separators=(",",":")).encode()).hexdigest()
    db.execute("BEGIN IMMEDIATE")
    try:
        rev, actual_epoch = db.execute("SELECT revision,epoch FROM state WHERE id=1").fetchone()
        if epoch != actual_epoch:
            raise UnknownOutcome("Epoch changed")
        prior = db.execute("SELECT digest,revision FROM receipt WHERE epoch=? AND owner=? AND request_id=?",(epoch,owner,request)).fetchone()
        if prior:
            if prior[0] != digest:
                raise Conflict("Request ID reused")
            db.execute("COMMIT")
            return prior[1]
        nxt = rev+1
        for ordinal,(fact_id, expected, payload) in enumerate(operations):
            current = db.execute("SELECT version FROM fact WHERE fact_id=?",(fact_id,)).fetchone()
            if (current[0] if current else 0) != expected:
                raise Conflict("Record version changed")
            db.execute("INSERT INTO fact VALUES(?,?,?) ON CONFLICT(fact_id) DO UPDATE SET version=excluded.version,payload=excluded.payload",(fact_id,expected+1,payload))
            db.execute("INSERT INTO change_log VALUES(?,?,?,?,?)",(nxt,ordinal,fact_id,expected+1,payload))
            if fault == "after_fact":
                raise RuntimeError("Injected failure")
        db.execute("UPDATE state SET revision=? WHERE id=1",(nxt,))
        db.execute("INSERT INTO receipt VALUES(?,?,?,?,?)",(epoch,owner,request,digest,nxt))
        if fault == "after_receipt":
            raise RuntimeError("Injected failure")
        db.execute("COMMIT")
        return nxt
    except BaseException:
        if db.in_transaction:
            db.execute("ROLLBACK")
        raise

def change_page(db, after_revision, upper_revision, epoch, last_key, limit):
    if not 1 <= limit <= 500 or after_revision > upper_revision:
        raise ValueError("Invalid page bounds")
    db.execute("BEGIN")
    try:
        current, actual_epoch = db.execute("SELECT revision,epoch FROM state WHERE id=1").fetchone()
        if epoch != actual_epoch or current != upper_revision:
            raise UnknownOutcome("Snapshot invalidated")
        rev, ordinal = last_key if last_key is not None else (after_revision,-1)
        rows = db.execute("""SELECT revision,ordinal,fact_id,version,payload FROM change_log
            WHERE revision>? AND revision<=? AND (revision>? OR (revision=? AND ordinal>?))
            ORDER BY revision,ordinal LIMIT ?""",(after_revision,upper_revision,rev,rev,ordinal,limit+1)).fetchall()
        db.execute("COMMIT")
        return rows[:limit],len(rows)<=limit
    except BaseException:
        if db.in_transaction:
            db.execute("ROLLBACK")
        raise

class StoreTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.path=Path(self.tmp.name)/"synthetic.db"
        self.db=open_db(self.path)
        self.db.executescript(SQL)
    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()
    def counts(self):
        return tuple(self.db.execute("SELECT count(*) FROM "+t).fetchone()[0] for t in ("fact","change_log","receipt"))
    def write(self, request="r", rows=None, fault=None, epoch=0):
        return commit_batch(self.db,"synthetic-a",request,epoch,rows if rows is not None else [("f",0,"synthetic payload")],fault)
    def test_atomic_revision_and_page(self):
        self.assertEqual(self.write(rows=[("a",0,"A"),("b",0,"B")]),1)
        a,done=change_page(self.db,0,1,0,None,1)
        self.assertFalse(done)
        b,done=change_page(self.db,0,1,0,a[-1][:2],1)
        self.assertTrue(done)
        self.assertEqual([x[:2] for x in a+b],[(1,0),(1,1)])
    def test_retry_after_reopen(self):
        self.assertEqual(self.write(),1)
        self.db.close()
        self.db=open_db(self.path)
        self.assertEqual(self.write(),1)
        self.assertEqual(self.counts(),(1,1,1))
    def test_request_conflict(self):
        self.write()
        with self.assertRaises(Conflict):
            self.write(rows=[("f",1,"other")])
        self.assertEqual(self.counts(),(1,1,1))
    def test_rollback_fact(self):
        with self.assertRaises(RuntimeError):
            self.write(fault="after_fact")
        self.assertEqual(self.counts(),(0,0,0))
        self.assertEqual(self.write(),1)
    def test_rollback_receipt(self):
        with self.assertRaises(RuntimeError):
            self.write(fault="after_receipt")
        self.assertEqual(self.counts(),(0,0,0))
        self.assertEqual(self.write(),1)
    def test_version_conflict_rolls_back_entire_batch(self):
        self.write()
        with self.assertRaises(Conflict):
            self.write("r2",[("new",0,"B"),("f",0,"C")])
        self.assertEqual(self.counts(),(1,1,1))
        self.assertEqual(self.write("r2",[("f",1,"new")]),2)
        self.assertEqual(self.db.execute("SELECT version,payload FROM fact").fetchone(),(2,"new"))
    def test_snapshot_invalidated(self):
        self.write()
        self.write("r2",[("f",1,"changed")])
        with self.assertRaises(UnknownOutcome):
            change_page(self.db,0,1,0,None,1)
    def test_epoch_refuses_replay(self):
        self.write()
        self.db.execute("UPDATE state SET epoch=1")
        with self.assertRaises(UnknownOutcome):
            self.write()
        with self.assertRaises(UnknownOutcome):
            change_page(self.db,0,1,0,None,1)
        self.assertEqual(self.counts(),(1,1,1))

if __name__=="__main__":
    unittest.main(verbosity=2)
