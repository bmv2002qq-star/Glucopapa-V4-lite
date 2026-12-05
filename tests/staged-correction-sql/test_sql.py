"""Check actual staged SQL on SQLite, not an Android runtime test."""
import json, re, sqlite3, tempfile, unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
PKG="org/glukopapa/v4/lite/g0/core"
P="synthetic-p1"; F="synthetic-fact"; T="2026-01-01T00:00:00Z"
def sql(path,start,end):
    code=(ROOT/path).read_text().split(start,1)[1].split(end,1)[0]
    return [json.loads(x) for x in re.findall(r'db\.execSQL\(("(?:[^"\\]|\\.)*")\);',code)]
def open_db(path):
    db=sqlite3.connect(path,isolation_level=None)
    db.execute("PRAGMA foreign_keys=ON")
    return db
def schema(db):
    base=sql(f"core/domain/android/{PKG}/TypedFixtureStore.java","public void onCreate(SQLiteDatabase db)","@Override public void onUpgrade")
    cgm=sql(f"core/domain/android/{PKG}/UnifiedFixture.java","static void createCgmTable(SQLiteDatabase db)","record CgmEntry")
    correction=sql(f"core/correction/android/{PKG}/CorrectionFixtureStore.java","static void createTables(SQLiteDatabase db)","private static boolean fixture")
    assert len(base)==7 and len(cgm)==1 and len(correction)==2
    for x in base+cgm+correction:db.execute(x)
def seed(db):
    db.execute("INSERT INTO fact VALUES(?,?,?,?,?,?,?,?,?)",(P,F,"M02","MEAL",0,1,T,T,1))
    db.execute("INSERT INTO meal VALUES(?,?,?)",(P,F,None))
    db.execute("INSERT INTO receipt VALUES(?,?,?,?,?,?,?)",(P,"M02",0,"synthetic-original","a"*64,F,1))
    db.execute("UPDATE state SET revision=1")
def history(db,version=2,rev=2,profile=P,id=F,state="VOIDED"):
    db.execute("INSERT INTO correction_history VALUES(?,?,?,?,?,?,?,?,?,?,?)",(profile,id,version,rev,0,"M02","MEAL",state,T,T,b"synthetic-envelope"))
def receipt(db,request="synthetic-correction",previous=1,version=2,rev=2,actor="M01"):
    db.execute("INSERT INTO correction_receipt VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",(P,actor,0,request,F,previous,version,rev,"M02","MEAL","VOIDED","b"*64))
def original(db):
    return db.execute("""SELECT r.digest,r.fact_id,f.version,r.revision FROM receipt r JOIN fact f
    ON r.profile=f.profile AND r.fact_id=f.id AND r.owner=f.owner AND r.epoch=f.epoch AND r.revision=f.revision
    WHERE r.profile=? AND r.owner='M02' AND r.epoch=0 AND r.request_id='synthetic-original'""",(P,)).fetchone()
class Proof(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.path=Path(self.tmp.name)/"fixture.db"
        self.db=open_db(self.path);schema(self.db);seed(self.db)
    def tearDown(self):
        self.db.close();self.tmp.cleanup()
    def test_original_immutable(self):
        before=original(self.db)
        history(self.db);receipt(self.db)
        self.assertEqual(original(self.db),before)
        self.assertEqual(self.db.execute("PRAGMA foreign_key_check").fetchall(),[])
    def test_rollback(self):
        for stage in (1,2):
            self.db.execute("BEGIN IMMEDIATE")
            history(self.db)
            if stage==2:receipt(self.db);self.db.execute("UPDATE state SET revision=2")
            self.db.execute("ROLLBACK")
            self.assertEqual(self.db.execute("SELECT count(*) FROM correction_history").fetchone()[0],0)
            self.assertEqual(self.db.execute("SELECT count(*) FROM correction_receipt").fetchone()[0],0)
            self.assertEqual(self.db.execute("SELECT revision FROM state").fetchone()[0],1)
    def test_constraints(self):
        for kwargs in (dict(version=1),dict(id="synthetic-absent"),dict(profile="synthetic-p2"),dict(state="UNKNOWN")):
            with self.assertRaises(sqlite3.IntegrityError):history(self.db,**kwargs)
        history(self.db)
        with self.assertRaises(sqlite3.IntegrityError):history(self.db)
        with self.assertRaises(sqlite3.IntegrityError):history(self.db,version=3,rev=2)
        with self.assertRaises(sqlite3.IntegrityError):receipt(self.db,previous=0)
        with self.assertRaises(sqlite3.IntegrityError):receipt(self.db,previous=2,version=3)
        receipt(self.db)
        with self.assertRaises(sqlite3.IntegrityError):receipt(self.db)
    def test_reopen_and_scope(self):
        history(self.db);receipt(self.db);self.db.execute("UPDATE state SET revision=2")
        self.db.close();self.db=open_db(self.path)
        self.assertEqual(self.db.execute("SELECT version,revision,state FROM correction_history WHERE profile=? AND id=? ORDER BY version DESC LIMIT 1",(P,F)).fetchone(),(2,2,"VOIDED"))
        self.assertEqual(self.db.execute("SELECT count(*) FROM correction_receipt WHERE profile=? AND actor='M03'",(P,)).fetchone()[0],0)
        self.assertEqual(original(self.db)[2:],(1,1))
    def test_cross_namespace_requires_transactional_guard(self):
        # Separate tables deliberately do not themselves prevent collision. Runtime must check both.
        history(self.db);receipt(self.db,request="synthetic-original",actor="M02")
        create=self.db.execute("SELECT 1 FROM receipt WHERE profile=? AND owner='M02' AND epoch=0 AND request_id='synthetic-original'",(P,)).fetchone()
        correction=self.db.execute("SELECT 1 FROM correction_receipt WHERE profile=? AND actor='M02' AND epoch=0 AND request_id='synthetic-original'",(P,)).fetchone()
        self.assertIsNotNone(create);self.assertIsNotNone(correction)
    def test_shared_revision_requires_guard(self):
        # Across different tables a UNIQUE constraint cannot ensure one global revision.
        history(self.db,rev=1)
        self.assertEqual(self.db.execute("SELECT revision FROM correction_history").fetchone()[0],original(self.db)[3])
        # This is a deliberately corrupted fixture. Runtime snapshot must reject the collision.
if __name__=="__main__":unittest.main(verbosity=2)
