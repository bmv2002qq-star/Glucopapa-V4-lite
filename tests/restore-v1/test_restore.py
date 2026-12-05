"""SQLite backup/restore reference on exclusively synthetic data, not Android code."""
import hashlib
import importlib.util
import sqlite3
import tempfile
import unittest
from pathlib import Path

spec=importlib.util.spec_from_file_location("store_reference",Path(__file__).resolve().parents[1]/"sqlite-v1"/"test_store.py")
ref=importlib.util.module_from_spec(spec)
spec.loader.exec_module(ref)

def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def backup(db,path):
    if path.exists():
        raise ValueError("Snapshot path already exists")
    with sqlite3.connect(path) as dst:
        db.backup(dst)
    return sha256(path)

def restore(db,path,digest,fault=False):
    # Only fixture-generated snapshots. Digest here is supplied by the trusted test harness.
    # This is not an authentication mechanism for arbitrary user-provided files.
    if sha256(path)!=digest:
        raise ValueError("Snapshot digest mismatch")
    with sqlite3.connect(path.resolve().as_uri()+"?mode=ro",uri=True) as snap:
        snap.execute("PRAGMA trusted_schema=OFF")
        if snap.execute("PRAGMA integrity_check").fetchall()!=[("ok",)]:
            raise ValueError("Snapshot integrity")
        if snap.execute("PRAGMA foreign_key_check").fetchall():
            raise ValueError("Snapshot references")
        sv,se=snap.execute("SELECT revision,epoch FROM state WHERE id=1").fetchone()
        facts=snap.execute("SELECT fact_id,version,payload FROM fact").fetchall()
        changes=snap.execute("SELECT revision,ordinal,fact_id,version,payload FROM change_log").fetchall()
        receipts=snap.execute("SELECT epoch,owner,request_id,digest,revision FROM receipt").fetchall()
    if not (0<=sv<=9007199254740990 and 0<=se<=9007199254740990):
        raise ValueError("Snapshot versions")
    db.execute("BEGIN IMMEDIATE")
    try:
        lv,le=db.execute("SELECT revision,epoch FROM state WHERE id=1").fetchone()
        if max(lv,sv,le,se)>=9007199254740991:
            raise ValueError("Version exhausted")
        # Keep live generation monotonic even when restoring a much older snapshot.
        epoch=max(le,se)+1
        revision=max(lv,sv)+1
        for table in ("change_log","receipt","fact"):
            db.execute("DELETE FROM "+table)
        db.executemany("INSERT INTO fact VALUES(?,?,?)",facts)
        db.executemany("INSERT INTO change_log VALUES(?,?,?,?,?)",changes)
        db.executemany("INSERT INTO receipt VALUES(?,?,?,?,?)",receipts)
        db.execute("UPDATE state SET revision=?,epoch=? WHERE id=1",(revision,epoch))
        if fault:
            raise RuntimeError("Synthetic restore fault")
        db.execute("COMMIT")
        return revision,epoch
    except BaseException:
        if db.in_transaction:
            db.execute("ROLLBACK")
        raise

class RestoreTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.dir=Path(self.tmp.name)
        self.live=self.dir/"live.db"
        self.db=ref.open_db(self.live)
        self.db.executescript(ref.SQL)
    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()
    def state(self):
        return self.db.execute("SELECT revision,epoch FROM state WHERE id=1").fetchone()
    def write(self,r="r",epoch=0,version=0,payload="synthetic:a"):
        return ref.commit_batch(self.db,"synthetic-a",r,epoch,[("f",version,payload)])
    def read(self):
        return self.db.execute("SELECT fact_id,version,payload FROM fact ORDER BY fact_id").fetchall()
    def receipt_count(self):
        return self.db.execute("SELECT count(*) FROM receipt").fetchone()[0]
    def test_restore_before_write_unknown(self):
        p=self.dir/"before.db"
        h=backup(self.db,p)
        self.write()
        self.assertEqual(restore(self.db,p,h),(2,1))
        self.assertEqual(self.read(),[])
        self.assertEqual(self.receipt_count(),0)
        with self.assertRaises(ref.UnknownOutcome):
            self.write()
        self.assertEqual(self.read(),[])
    def test_restore_after_write_preserves_fact_not_replay(self):
        self.write()
        p=self.dir/"after.db"
        h=backup(self.db,p)
        self.write("r2",version=1,payload="synthetic:b")
        self.assertEqual(restore(self.db,p,h),(3,1))
        self.assertEqual(self.read(),[("f",1,"synthetic:a")])
        self.assertEqual(self.receipt_count(),1)
        with self.assertRaises(ref.UnknownOutcome):
            self.write()
        self.assertEqual(self.receipt_count(),1)
        with self.assertRaises(ref.UnknownOutcome):
            ref.change_page(self.db,0,1,0,None,1)
    def test_failed_restore_rolls_back(self):
        p=self.dir/"before.db"
        h=backup(self.db,p)
        self.write()
        with self.assertRaises(RuntimeError):
            restore(self.db,p,h,fault=True)
        self.assertEqual(self.state(),(1,0))
        self.assertEqual(self.read(),[("f",1,"synthetic:a")])
        self.assertEqual(self.write(),1)
        self.assertEqual(self.receipt_count(),1)
    def test_digest_mismatch_no_mutation(self):
        self.write()
        p=self.dir/"snapshot.db"
        h=backup(self.db,p)
        p.write_bytes(p.read_bytes()+b"corrupt")
        with self.assertRaises(ValueError):
            restore(self.db,p,h)
        self.assertEqual(self.state(),(1,0))
        self.assertEqual(self.read(),[("f",1,"synthetic:a")])
    def test_repeated_restore_monotonic_and_reopen(self):
        self.write()
        p=self.dir/"snapshot.db"
        h=backup(self.db,p)
        self.assertEqual(restore(self.db,p,h),(2,1))
        self.assertEqual(restore(self.db,p,h),(3,2))
        self.db.close()
        self.db=ref.open_db(self.live)
        self.assertEqual(self.state(),(3,2))
        self.assertEqual(self.read(),[("f",1,"synthetic:a")])
        with self.assertRaises(ref.UnknownOutcome):
            self.write(epoch=1)
        self.assertEqual(self.receipt_count(),1)
    def test_snapshot_integrity_failure(self):
        self.write()
        p=self.dir/"bad.db"
        h=backup(self.db,p)
        # Even a newly calculated digest does not make broken database bytes valid.
        p.write_bytes(b"not a sqlite database")
        with self.assertRaises(sqlite3.DatabaseError):
            restore(self.db,p,sha256(p))
        self.assertEqual(self.state(),(1,0))
        self.assertEqual(self.receipt_count(),1)

if __name__=="__main__":
    unittest.main(verbosity=2)
