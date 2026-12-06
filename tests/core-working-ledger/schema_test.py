"""Execution of the exact Android assets on SQLite; not an emulator test."""
import concurrent.futures
import pathlib
import sqlite3
import tempfile
import unittest
import uuid

SCHEMA = pathlib.Path(__file__).resolve().parents[2] / "core/working/assets/v4-working-ledger-v1.sql"
T = "2026-01-01T00:00:00Z"

def connect(path):
    db = sqlite3.connect(path, isolation_level=None)
    db.execute("PRAGMA foreign_keys=ON")
    return db

def add(db, profile="p", owner="M02", kind="MEAL", request="r", epoch=0, revision=1,
        fact=None, linked=None, verb="INSERT", payload=b"example only"):
    fact = fact or str(uuid.uuid4())
    db.execute(f"""{verb} INTO core_fact
        (profile_id,fact_id,owner,kind,request_id,request_digest,epoch,revision,
         occurred_at_utc,confirmed_at_utc,meal_fact_id,payload)
        VALUES (?,?,?,?,?,?,?,?,?,?,?,?)""",
        (profile,fact,owner,kind,request,"a"*64,epoch,revision,T,T,linked,payload))
    return fact

class Ledger(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = str(pathlib.Path(self.tmp.name) / "v4.sqlite")
        self.db = connect(self.path)
        for stmt in SCHEMA.read_text().split("-- @statement"):
            self.db.execute(stmt)
    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()
    def init(self, *profiles):
        self.db.executemany("INSERT INTO core_profile VALUES(?,0,0)", ((p,) for p in profiles))
    def head(self, profile="p"):
        return self.db.execute("SELECT epoch,revision FROM core_profile WHERE profile_id=?", (profile,)).fetchone()
    def test_absent_profile_and_no_seed(self):
        self.assertIsNone(self.head())
        self.assertFalse(self.db.execute("SELECT * FROM core_fact").fetchall())
        with self.assertRaises(sqlite3.IntegrityError):
            add(self.db)
    def test_revision_link_and_reopen(self):
        self.init("p")
        meal = add(self.db)
        shot = add(self.db, owner="M03", kind="INJECTION", linked=meal, revision=2)
        self.db.close()
        self.db = connect(self.path)
        self.assertEqual(self.head(), (0,2))
        self.assertEqual(self.db.execute("SELECT fact_id,meal_fact_id FROM core_fact WHERE owner='M03'").fetchone(), (shot,meal))
        self.assertEqual(self.db.execute("PRAGMA foreign_key_check").fetchall(), [])
    def test_duplicate_and_replace_fail(self):
        self.init("p")
        original = add(self.db)
        for verb in ("INSERT", "INSERT OR REPLACE"):
            with self.assertRaises(sqlite3.IntegrityError):
                add(self.db, revision=2, verb=verb)
            with self.assertRaises(sqlite3.IntegrityError):
                add(self.db, request="new", fact=original, revision=2, verb=verb)
        self.assertEqual(self.head(), (0,1))
        self.assertEqual(self.db.execute("SELECT fact_id FROM core_fact").fetchall(), [(original,)])
    def test_epoch_and_wrong_revision_fail(self):
        self.init("p")
        for opts in ({"epoch":1}, {"revision":2}):
            with self.assertRaises(sqlite3.IntegrityError):
                add(self.db, **opts)
        self.assertEqual(self.head(), (0,0))
    def test_cross_profile_and_nonmeal_link_fail(self):
        self.init("p","q")
        meal = add(self.db, profile="q")
        nonmeal = add(self.db, owner="M03", kind="INJECTION")
        for linked in (meal,nonmeal,str(uuid.uuid4())):
            with self.assertRaises(sqlite3.IntegrityError):
                add(self.db, owner="M03", kind="INJECTION", linked=linked, request="x", revision=2)
        self.assertEqual(self.head(), (0,1))
        self.assertEqual(self.head("q"), (0,1))
    def test_type_and_payload_constraints(self):
        self.init("p")
        for opts in ({"owner":"M03"}, {"payload":b""}, {"payload":"not bytes"}, {"payload":b"a"*131073}):
            with self.assertRaises(sqlite3.IntegrityError):
                add(self.db, **opts)
        self.assertEqual(self.head(), (0,0))
    def test_rollback_removes_fact_and_revision(self):
        self.init("p")
        self.db.execute("BEGIN")
        add(self.db)
        self.assertEqual(self.head(), (0,1))
        self.db.execute("ROLLBACK")
        self.assertEqual(self.head(), (0,0))
        self.assertEqual(self.db.execute("SELECT count(*) FROM core_fact").fetchone()[0], 0)
    def test_history_is_immutable(self):
        self.init("p")
        add(self.db)
        for stmt in ("DELETE FROM core_fact","UPDATE core_fact SET payload=x'61'","UPDATE OR REPLACE core_fact SET revision=2"):
            with self.assertRaises(sqlite3.IntegrityError):
                self.db.execute(stmt)
        self.assertEqual(self.head(), (0,1))
    def test_competing_writers_same_request(self):
        self.init("p")
        def submit(_):
            db = connect(self.path)
            try:
                db.execute("BEGIN IMMEDIATE")
                revision = db.execute("SELECT revision FROM core_profile WHERE profile_id='p'").fetchone()[0]+1
                try:
                    add(db, revision=revision)
                    db.execute("COMMIT")
                    return True
                except sqlite3.IntegrityError:
                    db.execute("ROLLBACK")
                    return False
            finally:
                db.close()
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            self.assertEqual(sorted(pool.map(submit, [1,2])), [False,True])
        self.assertEqual(self.head(), (0,1))

if __name__ == "__main__":
    unittest.main(verbosity=2)
