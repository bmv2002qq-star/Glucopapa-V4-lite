package org.glukopapa.v4.lite.g0.core;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.wire.FactWire;

/** TEST-only append-only correction store. No external endpoint.
 * Authorization context must originate in CORE. Current projection is internal until
 * a state-aware external journal contract is implemented and verified.
 */
final class CorrectionFixtureStore {
    private static final long MAX=9007199254740991L;
    enum Code { DENIED,CONFLICT,INVALID_INPUT,UNKNOWN_OUTCOME,NOT_AVAILABLE }
    sealed interface Result permits Committed,Failure{}
    record Committed(Receipt receipt) implements Result{}
    record Failure(Code code) implements Result{}
    record Head(String id,Actor owner,Kind kind,long version,long revision,State state,
                Instant occurred,Instant confirmed,byte[] payload){}
    enum Fault { NONE,AFTER_HISTORY,AFTER_RECEIPT }
    private final TypedFixtureStore store;
    CorrectionFixtureStore(TypedFixtureStore store){this.store=Objects.requireNonNull(store);}
    static void createTables(SQLiteDatabase db){
        db.execSQL("CREATE TABLE correction_history(profile TEXT NOT NULL,id TEXT NOT NULL,version INTEGER NOT NULL CHECK(version>=2),revision INTEGER NOT NULL UNIQUE,epoch INTEGER NOT NULL,owner TEXT NOT NULL,kind TEXT NOT NULL,state TEXT NOT NULL CHECK(state IN('CONFIRMED','VOIDED')),occurred TEXT NOT NULL,confirmed TEXT NOT NULL,payload BLOB NOT NULL,PRIMARY KEY(profile,id,version),FOREIGN KEY(profile,id) REFERENCES fact(profile,id))");
        db.execSQL("CREATE TABLE correction_receipt(profile TEXT NOT NULL,actor TEXT NOT NULL,epoch INTEGER NOT NULL,request_id TEXT NOT NULL,fact_id TEXT NOT NULL,previous_version INTEGER NOT NULL,version INTEGER NOT NULL,revision INTEGER NOT NULL,owner TEXT NOT NULL,kind TEXT NOT NULL,state TEXT NOT NULL,digest TEXT NOT NULL,PRIMARY KEY(profile,actor,epoch,request_id),FOREIGN KEY(profile,fact_id,version) REFERENCES correction_history(profile,id,version),CHECK(version=previous_version+1))");
        db.execSQL("CREATE TRIGGER fact_global_revision BEFORE INSERT ON fact WHEN NEW.revision<= (SELECT revision FROM state WHERE id=1) OR NEW.revision>9007199254740991 OR EXISTS(SELECT 1 FROM cgm_reading WHERE revision=NEW.revision) OR EXISTS(SELECT 1 FROM correction_history WHERE revision=NEW.revision) BEGIN SELECT RAISE(ABORT,'Global revision collision'); END");
        db.execSQL("CREATE TRIGGER cgm_reading_global_revision BEFORE INSERT ON cgm_reading WHEN NEW.revision<= (SELECT revision FROM state WHERE id=1) OR NEW.revision>9007199254740991 OR EXISTS(SELECT 1 FROM fact WHERE revision=NEW.revision) OR EXISTS(SELECT 1 FROM correction_history WHERE revision=NEW.revision) BEGIN SELECT RAISE(ABORT,'Global revision collision'); END");
        db.execSQL("CREATE TRIGGER correction_history_global_revision BEFORE INSERT ON correction_history WHEN NEW.revision<= (SELECT revision FROM state WHERE id=1) OR NEW.revision>9007199254740991 OR EXISTS(SELECT 1 FROM fact WHERE revision=NEW.revision) OR EXISTS(SELECT 1 FROM cgm_reading WHERE revision=NEW.revision) BEGIN SELECT RAISE(ABORT,'Global revision collision'); END");
        db.execSQL("CREATE TRIGGER correction_namespace BEFORE INSERT ON correction_receipt WHEN EXISTS(SELECT 1 FROM receipt r WHERE r.profile=NEW.profile AND r.owner=NEW.actor AND r.epoch=NEW.epoch AND r.request_id=NEW.request_id) BEGIN SELECT RAISE(ABORT,'Request namespace collision'); END");
        db.execSQL("CREATE TRIGGER create_namespace BEFORE INSERT ON receipt WHEN EXISTS(SELECT 1 FROM correction_receipt r WHERE r.profile=NEW.profile AND r.actor=NEW.owner AND r.epoch=NEW.epoch AND r.request_id=NEW.request_id) BEGIN SELECT RAISE(ABORT,'Request namespace collision'); END");
        db.execSQL("CREATE TRIGGER correction_history_identity BEFORE INSERT ON correction_history WHEN NOT EXISTS(SELECT 1 FROM fact f WHERE f.profile=NEW.profile AND f.id=NEW.id AND f.owner=NEW.owner AND f.kind=NEW.kind AND f.epoch=NEW.epoch) OR NEW.epoch!=(SELECT epoch FROM state WHERE id=1) OR NEW.version!=COALESCE((SELECT MAX(version) FROM correction_history h WHERE h.profile=NEW.profile AND h.id=NEW.id),1)+1 OR COALESCE((SELECT state FROM correction_history h WHERE h.profile=NEW.profile AND h.id=NEW.id ORDER BY version DESC LIMIT 1),'CONFIRMED')!='CONFIRMED' BEGIN SELECT RAISE(ABORT,'Correction history identity/version'); END");
        db.execSQL("CREATE TRIGGER correction_receipt_identity BEFORE INSERT ON correction_receipt WHEN NOT EXISTS(SELECT 1 FROM correction_history h WHERE h.profile=NEW.profile AND h.id=NEW.fact_id AND h.version=NEW.version AND h.revision=NEW.revision AND h.epoch=NEW.epoch AND h.owner=NEW.owner AND h.kind=NEW.kind AND h.state=NEW.state) OR NEW.actor NOT IN('M01',NEW.owner) BEGIN SELECT RAISE(ABORT,'Correction receipt identity'); END");
        db.execSQL("CREATE TRIGGER correction_history_no_update BEFORE UPDATE ON correction_history BEGIN SELECT RAISE(ABORT,'Immutable correction history'); END");
        db.execSQL("CREATE TRIGGER correction_history_no_delete BEFORE DELETE ON correction_history BEGIN SELECT RAISE(ABORT,'Immutable correction history'); END");
        db.execSQL("CREATE TRIGGER correction_receipt_no_update BEFORE UPDATE ON correction_receipt BEGIN SELECT RAISE(ABORT,'Immutable correction history'); END");
        db.execSQL("CREATE TRIGGER correction_receipt_no_delete BEFORE DELETE ON correction_receipt BEGIN SELECT RAISE(ABORT,'Immutable correction history'); END");
    }
    private static boolean fixture(String x){return x!=null&&x.matches("synthetic-[A-Za-z0-9_-]{1,100}");}
    private static boolean scope(Key k,Actor trustedActor,String trustedProfile){
        return k!=null&&k.actor()==trustedActor&&k.profile().equals(trustedProfile)&&
            ("synthetic-p1".equals(trustedProfile)||"synthetic-p2".equals(trustedProfile))&&fixture(k.requestId());
    }
    private static Failure fail(Code c){return new Failure(c);}
    private static String[] keyArgs(Key k){return new String[]{k.profile(),k.actor().name(),Long.toString(k.epoch()),k.requestId()};}
    static boolean hasCorrectionRequest(SQLiteDatabase db,String profile,String actor,long epoch,String request){
        try(Cursor c=db.rawQuery("SELECT 1 FROM correction_receipt WHERE profile=? AND actor=? AND epoch=? AND request_id=?",
                new String[]{profile,actor,Long.toString(epoch),request})){return c.moveToFirst();}
    }
    private static boolean hasCreateRequest(SQLiteDatabase db,Key k){
        try(Cursor c=db.rawQuery("SELECT 1 FROM receipt WHERE profile=? AND owner=? AND epoch=? AND request_id=?",keyArgs(k))){
            return c.moveToFirst();
        }
    }
    private static Receipt prior(SQLiteDatabase db,Key k){
        try(Cursor c=db.rawQuery("SELECT r.fact_id,r.owner,r.kind,r.previous_version,r.version,r.state,r.revision,r.digest FROM correction_receipt r JOIN correction_history h ON r.profile=h.profile AND r.fact_id=h.id AND r.version=h.version AND r.revision=h.revision AND r.epoch=h.epoch AND r.owner=h.owner AND r.kind=h.kind AND r.state=h.state WHERE r.profile=? AND r.actor=? AND r.epoch=? AND r.request_id=?",keyArgs(k))){
            if(!c.moveToFirst())return null;
            return new Receipt(k,c.getString(0),Actor.valueOf(c.getString(1)),Kind.valueOf(c.getString(2)),
                c.getLong(3),c.getLong(4),State.valueOf(c.getString(5)),c.getLong(6),c.getString(7));
        }
    }
    /** The envelope is private versioned payload encoding, never passed to the submission service. */
    static byte[] encodePayload(String profile,long epoch,Instant occurred,Instant confirmed,Replacement p){
        FactWire.Payload payload;
        if(p instanceof Meal m)payload=new FactWire.MealData(m.payload(),m.payload().totals());
        else if(p instanceof Injection i)payload=new FactWire.InjectionData(i.payload());
        else throw new IllegalArgumentException("Missing payload");
        return FactWire.encodeRequest(new FactWire.Submit("synthetic-history",profile,epoch,occurred,confirmed,payload));
    }
    private static Head latest(SQLiteDatabase db,UnifiedFixture.Snapshot base,String id){
        var original=base.facts().stream().filter(f->f.id().equals(id)).findFirst().orElse(null);
        if(original==null)return null;
        try(Cursor c=db.rawQuery("SELECT owner,kind,version,revision,state,occurred,confirmed,payload FROM correction_history WHERE profile=? AND id=? AND epoch=? ORDER BY version DESC LIMIT 1",
                new String[]{base.profile(),id,Long.toString(base.epoch())})){
            if(c.moveToFirst()){
                if(!original.owner().equals(c.getString(0))||!original.kind().equals(c.getString(1))||c.getLong(3)>base.revision())
                    throw new IllegalStateException("History identity");
                byte[] payload=c.getBlob(7);
                var decoded=FactWire.decodeRequest(payload);
                if(!(decoded instanceof FactWire.Submit s)||!s.requestId().equals("synthetic-history")||!s.profile().equals(base.profile())||s.epoch()!=base.epoch()||
                    !s.occurred().equals(Instant.parse(c.getString(5)))||
                    s.confirmed().isAfter(Instant.parse(c.getString(6)))||
                    ("CONFIRMED".equals(c.getString(4))&&!s.confirmed().equals(Instant.parse(c.getString(6))))||
                    ("MEAL".equals(c.getString(1))&&!(s.payload() instanceof FactWire.MealData))||
                    ("INJECTION".equals(c.getString(1))&&!(s.payload() instanceof FactWire.InjectionData)))
                    throw new IllegalStateException("History payload identity");
                return new Head(id,Actor.valueOf(c.getString(0)),Kind.valueOf(c.getString(1)),c.getLong(2),c.getLong(3),
                    State.valueOf(c.getString(4)),Instant.parse(c.getString(5)),Instant.parse(c.getString(6)),payload);
            }
        }
        Replacement p=original.meal()!=null?new Meal(original.meal()):new Injection(original.injection());
        return new Head(id,Actor.valueOf(original.owner()),Kind.valueOf(original.kind()),original.version(),original.revision(),
            State.CONFIRMED,original.occurred(),original.confirmed(),encodePayload(base.profile(),base.epoch(),original.occurred(),original.confirmed(),p));
    }
    record CurrentFact(String id,Actor owner,Kind kind,long version,long revision,State state,
                       Instant occurred,Instant confirmed,Replacement payload){}
    record CurrentSnapshot(String profile,long revision,long epoch,List<CurrentFact> facts,
                           List<UnifiedFixture.CgmEntry> cgm){}
    private static boolean sameNumber(java.math.BigDecimal a,java.math.BigDecimal b){
        return a==null?b==null:b!=null&&a.compareTo(b)==0;
    }
    private static boolean sameTotals(org.glukopapa.v4.lite.contract.FactCodec.Nutrients a,
                                      org.glukopapa.v4.lite.contract.FactCodec.Nutrients b){
        return sameNumber(a.carbsG(),b.carbsG())&&sameNumber(a.proteinG(),b.proteinG())&&
            sameNumber(a.fatG(),b.fatG())&&sameNumber(a.kcal(),b.kcal());
    }
    /** Internal projection only; callers must not treat a VOIDED row as an active fact. */
    CurrentSnapshot current(String profile,long epoch){
        var db=store.getReadableDatabase();db.beginTransaction();
        try{
            var snapshot=readCurrent(db,profile,epoch);
            db.setTransactionSuccessful();return snapshot;
        }finally{db.endTransaction();}
    }
    /** Caller owns transaction; usable for a model input snapshot sharing the settings revision. */
    static CurrentSnapshot readCurrent(SQLiteDatabase db,String profile,long epoch){
            var base=UnifiedFixture.readBase(db,profile,epoch);
            var rows=new ArrayList<CurrentFact>();var revisions=new HashSet<Long>();
            for(var entry:base.cgm())revisions.add(entry.revision());
            for(var fact:base.facts()){
                Head h=latest(db,base,fact.id());
                if(h==null||h.revision()<1||h.revision()>base.revision()||!revisions.add(h.revision()))
                    throw new IllegalStateException("Current revision integrity");
                var envelope=(FactWire.Submit)FactWire.decodeRequest(h.payload());
                Replacement payload;
                if(envelope.payload() instanceof FactWire.MealData m){
                    if(!sameTotals(m.meal().totals(),m.declaredTotals()))
                        throw new IllegalStateException("History meal totals");
                    payload=new Meal(m.meal());
                }else if(envelope.payload() instanceof FactWire.InjectionData i)payload=new Injection(i.injection());
                else throw new IllegalStateException("History kind");
                rows.add(new CurrentFact(h.id(),h.owner(),h.kind(),h.version(),h.revision(),h.state(),
                    h.occurred(),h.confirmed(),payload));
            }
            rows.sort(Comparator.comparingLong(CurrentFact::revision));
            return new CurrentSnapshot(profile,base.revision(),epoch,List.copyOf(rows),base.cgm());
    }
    private static boolean replacementAllowed(SQLiteDatabase db,UnifiedFixture.Snapshot base,Replacement p){
        if(p instanceof Meal m){
            if(m.payload().planId()!=null&&!fixture(m.payload().planId()))return false;
            for(var row:m.payload().items())if(!fixture(row.rowId())||!fixture(row.productId())||!fixture(row.source())||!fixture(row.version()))return false;
            return true;
        }
        if(p instanceof Injection i){
            if(!fixture(i.payload().medicationId()))return false;
            String link=i.payload().mealFactId();
            if(link==null)return true;
            Head linked=latest(db,base,link);
            return linked!=null&&linked.kind()==Kind.MEAL&&linked.owner()==Actor.M02&&linked.state()==State.CONFIRMED;
        }
        return false;
    }
    Result correct(Actor trustedActor,String trustedProfile,Request request,Fault fault){
        if(request==null||!scope(request.key(),trustedActor,trustedProfile)||!fixture(request.factId()))return fail(Code.DENIED);
        String digest=CorrectionCodec.digest(request);Key k=request.key();
        var db=store.getWritableDatabase();db.beginTransaction();
        try{
            long[] stamp=TypedFixtureStore.state(db);
            if(stamp[1]!=k.epoch()||TypedFixtureStore.historicalRequest(db,k.profile(),k.actor().name(),k.epoch(),k.requestId()))return fail(Code.UNKNOWN_OUTCOME);
            if(hasCreateRequest(db,k))return fail(Code.CONFLICT);
            Receipt old=prior(db,k);
            if(old!=null)return CorrectionCodec.matches(request,old,stamp[1])?new Committed(old):fail(Code.CONFLICT);
            var base=UnifiedFixture.readBase(db,k.profile(),k.epoch());
            Head h=latest(db,base,request.factId());
            if(h==null||h.owner()!=request.owner()||h.kind()!=request.kind())return fail(Code.DENIED);
            if(h.version()!=request.expectedVersion()||h.state()!=State.CONFIRMED||stamp[0]>=MAX)return fail(Code.CONFLICT);
            if(request.confirmedAt().isBefore(h.confirmed()))return fail(Code.INVALID_INPUT);
            Instant occurred=h.occurred();
            byte[] payload=h.payload();
            if(request.state()==State.CONFIRMED){
                if(!replacementAllowed(db,base,request.replacement()))return fail(Code.INVALID_INPUT);
                occurred=request.occurredAt();
                payload=encodePayload(k.profile(),k.epoch(),occurred,request.confirmedAt(),request.replacement());
            }
            long version=h.version()+1,revision=stamp[0]+1;
            db.execSQL("INSERT INTO correction_history VALUES(?,?,?,?,?,?,?,?,?,?,?)",new Object[]{
                k.profile(),h.id(),version,revision,k.epoch(),h.owner().name(),h.kind().name(),request.state().name(),
                occurred.toString(),request.confirmedAt().toString(),payload});
            if(fault==Fault.AFTER_HISTORY)throw new IllegalStateException("Injected correction history rollback");
            db.execSQL("INSERT INTO correction_receipt VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{
                k.profile(),k.actor().name(),k.epoch(),k.requestId(),h.id(),h.version(),version,revision,
                h.owner().name(),h.kind().name(),request.state().name(),digest});
            db.execSQL("UPDATE state SET revision=? WHERE id=1",new Object[]{revision});
            if(fault==Fault.AFTER_RECEIPT)throw new IllegalStateException("Injected correction receipt rollback");
            Receipt receipt=new Receipt(k,h.id(),h.owner(),h.kind(),h.version(),version,request.state(),revision,digest);
            db.setTransactionSuccessful();return new Committed(receipt);
        }finally{db.endTransaction();}
    }
    Result lookup(Actor trustedActor,String trustedProfile,Key k){
        if(!scope(k,trustedActor,trustedProfile))return fail(Code.DENIED);
        var db=store.getReadableDatabase();db.beginTransaction();
        try{
            if(TypedFixtureStore.state(db)[1]!=k.epoch()||TypedFixtureStore.historicalRequest(db,k.profile(),k.actor().name(),k.epoch(),k.requestId()))return fail(Code.UNKNOWN_OUTCOME);
            Receipt receipt=prior(db,k);db.setTransactionSuccessful();
            return receipt==null?fail(Code.NOT_AVAILABLE):new Committed(receipt);
        }finally{db.endTransaction();}
    }
}
