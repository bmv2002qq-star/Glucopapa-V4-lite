"""Synthetic SQLite correction migration reference. Not an Android migration or treatment engine."""
import hashlib
import json
import re
import sqlite3
import tempfile
import unittest
from pathlib import Path

SOURCE=Path(__file__).resolve().parents[2]/"core/domain/android/org/glukopapa/v4/lite/g0/core/TypedFixtureStore.java"
T="2026-01-01T00:00:00Z"
C="2026-01-01T01:00:00Z"
PROFILE="synthetic-p1"
MAX=9007199254740991

class Conflict(Exception): pass
class Denied(Exception): pass
class Unknown(Exception): pass

def db_open(path):
    db=sqlite3.connect(path,isolation_level=None)
    db.execute("PRAGMA foreign_keys=ON")
    return db

def initial_schema(db):
    code=SOURCE.read_text().split("public void onCreate(SQLiteDatabase db)",1)[1].split("@Override public void onUpgrade",1)[0]
    statements=re.findall(r'db\.execSQL\(("(?:[^"\\]|\\.)*")\);',code)
    assert len(statements)==7, "TypedFixtureStore schema changed; review migration"
    for sql in statements: db.execute(json.loads(sql))

def canonical(value):
    return json.dumps(value,ensure_ascii=False,sort_keys=True,separators=(",",":"),allow_nan=False)

def fixture_id(x):
    return isinstance(x,str) and re.fullmatch(r"synthetic-[A-Za-z0-9_-]{1,100}",x) is not None

def original_payload(db,p,f,k):
    if k=="MEAL":
        plan=db.execute("SELECT plan_id FROM meal WHERE profile=? AND id=?",(p,f)).fetchone()
        if plan is None: raise ValueError("Missing meal")
        rows=db.execute("SELECT row_id,product,source,product_version,unit,portion,carbs,protein,fat,kcal FROM meal_line WHERE profile=? AND id=? ORDER BY row_id",(p,f)).fetchall()
        if not rows: raise ValueError("Missing meal lines")
        return {"plan_id":plan[0],"lines":[list(x) for x in rows]}
    if k=="INJECTION":
        row=db.execute("SELECT medication,insulin_class,recorded_units,meal_id FROM injection WHERE profile=? AND id=?",(p,f)).fetchone()
        if row is None: raise ValueError("Missing injection")
        return dict(zip(("medication","insulin_class","recorded_units","meal_id"),row))
    raise ValueError("Unexpected type")

def migrate(db,fail=False):
    db.execute("BEGIN IMMEDIATE")
    try:
        db.execute("""CREATE TABLE fact_history(profile TEXT NOT NULL,id TEXT NOT NULL,version INTEGER NOT NULL,
            revision INTEGER NOT NULL UNIQUE,owner TEXT NOT NULL,kind TEXT NOT NULL,epoch INTEGER NOT NULL,
            occurred TEXT NOT NULL,confirmed TEXT NOT NULL,correction_confirmed TEXT,state TEXT NOT NULL,
            payload TEXT NOT NULL,PRIMARY KEY(profile,id,version),
            FOREIGN KEY(profile,id) REFERENCES fact(profile,id),
            CHECK(state IN('CONFIRMED','VOIDED')))""")
        db.execute("""CREATE TABLE fact_head(profile TEXT NOT NULL,id TEXT NOT NULL,version INTEGER NOT NULL,
            PRIMARY KEY(profile,id),FOREIGN KEY(profile,id,version) REFERENCES fact_history(profile,id,version))""")
        db.execute("""CREATE TABLE correction_receipt(profile TEXT NOT NULL,actor TEXT NOT NULL,epoch INTEGER NOT NULL,
            request_id TEXT NOT NULL,digest TEXT NOT NULL,fact_id TEXT NOT NULL,previous_version INTEGER NOT NULL,
            version INTEGER NOT NULL,revision INTEGER NOT NULL,owner TEXT NOT NULL,kind TEXT NOT NULL,state TEXT NOT NULL,
            PRIMARY KEY(profile,actor,epoch,request_id),
            FOREIGN KEY(profile,fact_id,version) REFERENCES fact_history(profile,id,version),
            CHECK(version=previous_version+1))""")
        for p,f,owner,kind,epoch,v,occurred,confirmed,revision in db.execute("SELECT * FROM fact").fetchall():
            if v!=1: raise ValueError("Expected immutable original version")
            payload=canonical(original_payload(db,p,f,kind))
            db.execute("INSERT INTO fact_history VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                (p,f,v,revision,owner,kind,epoch,occurred,confirmed,None,"CONFIRMED",payload))
            db.execute("INSERT INTO fact_head VALUES(?,?,?)",(p,f,v))
        if fail: raise RuntimeError("Migration fault")
        if db.execute("PRAGMA foreign_key_check").fetchall(): raise ValueError("Foreign key violation")
        db.execute("COMMIT")
    except BaseException:
        if db.in_transaction: db.execute("ROLLBACK")
        raise

def original_receipt(db,p,owner,request,epoch):
    # Same join as current Android TypedFixtureStore.prior; must remain valid after corrections.
    return db.execute("""SELECT r.digest,r.fact_id,f.version,r.revision FROM receipt r JOIN fact f
        ON r.profile=f.profile AND r.fact_id=f.id AND r.owner=f.owner AND r.epoch=f.epoch AND r.revision=f.revision
        WHERE r.profile=? AND r.owner=? AND r.epoch=? AND r.request_id=?""",(p,owner,epoch,request)).fetchone()

def current(db,p,f):
    return db.execute("""SELECT h.version,h.revision,h.owner,h.kind,h.epoch,h.occurred,h.confirmed,h.state,h.payload
        FROM fact_head x JOIN fact_history h ON x.profile=h.profile AND x.id=h.id AND x.version=h.version
        WHERE x.profile=? AND x.id=?""",(p,f)).fetchone()

def correction_receipt(db,p,actor,request,epoch):
    if db.execute("SELECT epoch FROM state WHERE id=1").fetchone()[0]!=epoch: raise Unknown("Epoch changed")
    return db.execute("""SELECT digest,fact_id,previous_version,version,revision,owner,kind,state
        FROM correction_receipt WHERE profile=? AND actor=? AND epoch=? AND request_id=?""",(p,actor,epoch,request)).fetchone()

def validate_replacement(db,p,kind,epoch,payload):
    # Fixture-only validation. Real typed codec and data validation remain separate.
    if kind=="MEAL":
        if not isinstance(payload,dict) or set(payload)!={"plan_id","lines"} or not payload["lines"]:
            raise ValueError("Bad synthetic meal")
        for row in payload["lines"]:
            if not isinstance(row,list) or len(row)!=10 or not all(fixture_id(x) for x in row[:4]):
                raise ValueError("Bad synthetic line")
        if len({r[0] for r in payload["lines"]})!=len(payload["lines"]): raise ValueError("Duplicate line")
    elif kind=="INJECTION":
        if not isinstance(payload,dict) or set(payload)!={"medication","insulin_class","recorded_units","meal_id"} or not fixture_id(payload["medication"]):
            raise ValueError("Bad synthetic injection")
        if payload["meal_id"] is not None:
            linked=current(db,p,payload["meal_id"])
            if linked is None or linked[2:5]!=("M02","MEAL",epoch) or linked[7]!="CONFIRMED":
                raise ValueError("Wrong link")
    else: raise ValueError("Unsupported kind")

def correct(db,actor,p,request,epoch,f,expected,kind,state,at,payload=None,occurred=None,fault=None):
    if actor not in ("M01","M02","M03") or not all(fixture_id(x) for x in (p,request,f)):
        raise Denied("Scope")
    if kind not in ("MEAL","INJECTION") or state not in ("CONFIRMED","VOIDED") or not 1<=expected<MAX:
        raise ValueError("Invalid correction")
    if (actor=="M02" and kind!="MEAL") or (actor=="M03" and kind!="INJECTION"): raise Denied("Wrong port")
    if state=="VOIDED" and (payload is not None or occurred is not None): raise ValueError("VOID retains payload")
    if state=="CONFIRMED" and (payload is None or occurred is None): raise ValueError("Replacement required")
    # Fixed fixture timestamps, not a production UTC/digest codec.
    if at!=C or (occurred is not None and occurred!=T): raise ValueError("Fixture timestamp")
    digest=hashlib.sha256(canonical([p,actor,request,epoch,f,expected,kind,state,at,occurred,payload]).encode()).hexdigest()
    db.execute("BEGIN IMMEDIATE")
    try:
        rev,actual_epoch=db.execute("SELECT revision,epoch FROM state WHERE id=1").fetchone()
        if actual_epoch!=epoch: raise Unknown("Epoch changed")
        if original_receipt(db,p,actor,request,epoch) is not None: raise Conflict("Create request already used")
        prior=correction_receipt(db,p,actor,request,epoch)
        if prior:
            if prior[0]!=digest: raise Conflict("Request reused")
            db.execute("COMMIT")
            return prior
        prev=current(db,p,f)
        if prev is None or prev[3]!=kind or prev[4]!=epoch: raise Denied("Fact not available in scope")
        if (actor!="M01" and actor!=prev[2]): raise Denied("Owner mismatch")
        if prev[0]!=expected or prev[7]!="CONFIRMED": raise Conflict("Version changed or voided")
        if rev>=MAX: raise Conflict("Revision exhausted")
        if state=="VOIDED":
            next_payload=prev[8];next_occurred=prev[5]
        else:
            validate_replacement(db,p,kind,epoch,payload)
            next_payload=canonical(payload);next_occurred=occurred
        new_v=expected+1;new_rev=rev+1
        db.execute("INSERT INTO fact_history VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
            (p,f,new_v,new_rev,prev[2],kind,epoch,next_occurred,prev[6],at,state,next_payload))
        db.execute("UPDATE fact_head SET version=? WHERE profile=? AND id=? AND version=?",(new_v,p,f,expected))
        if fault=="history": raise RuntimeError("History fault")
        db.execute("INSERT INTO correction_receipt VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
            (p,actor,epoch,request,digest,f,expected,new_v,new_rev,prev[2],kind,state))
        db.execute("UPDATE state SET revision=? WHERE id=1",(new_rev,))
        if fault=="receipt": raise RuntimeError("Receipt fault")
        result=correction_receipt(db,p,actor,request,epoch)
        db.execute("COMMIT");return result
    except BaseException:
        if db.in_transaction: db.execute("ROLLBACK")
        raise

class CorrectionTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.path=Path(self.tmp.name)/"synthetic.db"
        self.db=db_open(self.path);initial_schema(self.db)
        for f,owner,k,r in [("synthetic-meal","M02","MEAL",1),("synthetic-injection","M03","INJECTION",2)]:
            self.db.execute("INSERT INTO fact VALUES(?,?,?,?,?,?,?,?,?)",(PROFILE,f,owner,k,0,1,T,T,r))
            self.db.execute("INSERT INTO receipt VALUES(?,?,?,?,?,?,?)",(PROFILE,owner,0,"synthetic-create","a"*64,f,r))
        self.db.execute("INSERT INTO meal VALUES(?,?,?)",(PROFILE,"synthetic-meal",None))
        self.db.execute("INSERT INTO meal_line VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
            (PROFILE,"synthetic-meal","synthetic-row","synthetic-product","synthetic-source","synthetic-v1","G","1","0.1",None,"0",None))
        self.db.execute("INSERT INTO injection VALUES(?,?,?,?,?,?)",(PROFILE,"synthetic-injection","synthetic-med","RAPID","1","synthetic-meal"))
        self.db.execute("UPDATE state SET revision=2 WHERE id=1")
    def tearDown(self):
        self.db.close();self.tmp.cleanup()
    def void(self,actor="M01",request="synthetic-correct",f="synthetic-meal",kind="MEAL",expected=1,epoch=0,fault=None):
        return correct(self.db,actor,PROFILE,request,epoch,f,expected,kind,"VOIDED",C,fault=fault)
    def count(self,table):
        return self.db.execute("SELECT count(*) FROM "+table).fetchone()[0]
    def test_migrate_original_receipt_survives_void(self):
        before=original_receipt(self.db,PROFILE,"M02","synthetic-create",0)
        migrate(self.db);v1=current(self.db,PROFILE,"synthetic-meal")
        result=self.void()
        self.assertEqual(result[2:5],(1,2,3))
        v2=current(self.db,PROFILE,"synthetic-meal")
        self.assertEqual(v1[8],v2[8]);self.assertEqual(v2[7],"VOIDED")
        self.assertEqual(original_receipt(self.db,PROFILE,"M02","synthetic-create",0),before)
        self.assertEqual(self.count("fact"),2);self.assertEqual(self.count("fact_history"),3)
        self.assertEqual(self.db.execute("PRAGMA foreign_key_check").fetchall(),[])
    def test_migration_rollback(self):
        with self.assertRaises(RuntimeError): migrate(self.db,fail=True)
        self.assertEqual(self.db.execute("SELECT count(*) FROM sqlite_master WHERE name='fact_history'").fetchone()[0],0)
        self.assertEqual(self.count("fact"),2);migrate(self.db)
        self.assertEqual(self.count("fact_history"),2)
    def test_retry_reopen(self):
        migrate(self.db);r=self.void()
        self.db.close();self.db=db_open(self.path)
        self.assertEqual(self.void(),r);self.assertEqual(self.count("correction_receipt"),1)
    def test_wrong_actor(self):
        migrate(self.db)
        with self.assertRaises(Denied): self.void(actor="M03")
        self.assertEqual(self.count("fact_history"),2)
    def test_create_request_collision(self):
        migrate(self.db)
        with self.assertRaises(Conflict): self.void(actor="M02",request="synthetic-create")
        self.assertEqual(self.count("correction_receipt"),0)
    def test_conflict_stale_request(self):
        migrate(self.db);self.void()
        with self.assertRaises(Conflict): self.void(request="synthetic-second")
        with self.assertRaises(Conflict): self.void(expected=2)
        self.assertEqual(self.count("fact_history"),3)
    def test_atomic_rollback(self):
        migrate(self.db)
        for fault in ("history","receipt"):
            with self.assertRaises(RuntimeError): self.void(fault=fault)
            self.assertEqual(self.count("fact_history"),2);self.assertEqual(self.count("correction_receipt"),0)
            self.assertEqual(current(self.db,PROFILE,"synthetic-meal")[0],1)
        self.assertEqual(self.void()[4],3)
    def test_epoch_and_actor_scoped_lookup(self):
        migrate(self.db);r=self.void()
        self.assertIsNone(correction_receipt(self.db,PROFILE,"M02","synthetic-correct",0))
        self.assertEqual(correction_receipt(self.db,PROFILE,"M01","synthetic-correct",0),r)
        self.db.execute("UPDATE state SET epoch=1")
        with self.assertRaises(Unknown): self.void()
        with self.assertRaises(Unknown): correction_receipt(self.db,PROFILE,"M01","synthetic-correct",0)
    def test_replacement_history_owner_unchanged(self):
        migrate(self.db);prev=current(self.db,PROFILE,"synthetic-meal")
        payload=json.loads(prev[8]);payload["lines"][0][7]="0.2"
        r=correct(self.db,"M01",PROFILE,"synthetic-edit",0,"synthetic-meal",1,"MEAL","CONFIRMED",C,payload,T)
        self.assertEqual(r[5:8],("M02","MEAL","CONFIRMED"))
        self.assertEqual(current(self.db,PROFILE,"synthetic-meal")[8],canonical(payload))
        self.assertEqual(self.db.execute("SELECT payload FROM fact_history WHERE profile=? AND id=? AND version=1",(PROFILE,"synthetic-meal")).fetchone()[0],prev[8])
    def test_link_target_voided(self):
        migrate(self.db);self.void()
        prior=current(self.db,PROFILE,"synthetic-injection");payload=json.loads(prior[8])
        with self.assertRaises(ValueError):
            correct(self.db,"M03",PROFILE,"synthetic-edit",0,"synthetic-injection",1,"INJECTION","CONFIRMED",C,payload,T)
        self.assertEqual(current(self.db,PROFILE,"synthetic-injection"),prior)

if __name__=="__main__": unittest.main(verbosity=2)
