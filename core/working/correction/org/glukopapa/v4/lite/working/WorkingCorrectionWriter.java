package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;
import java.util.Objects;
import java.util.function.Supplier;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Isolated V2 writer. No Activity, external caller, backup, or ordinary CORE build reaches it. */
final class WorkingCorrectionWriter {
    enum Code { SAVED, EXISTING, NOT_FOUND, DENIED, CONFLICT, RECEIPT_UNAVAILABLE, UNAVAILABLE }
    record Outcome(Code code,CorrectionCodec.Receipt receipt) {}
    private final Supplier<SQLiteDatabase> database;
    private final WorkingCorrectionPreview preview;
    WorkingCorrectionWriter(Supplier<SQLiteDatabase> database,WorkingCorrectionPreview preview){
        this.database=Objects.requireNonNull(database);this.preview=Objects.requireNonNull(preview);
    }

    /** Native confirmation boundary is required before any future UI calls this isolated writer. */
    Outcome confirmed(WorkingCorrectionPreview.Ticket ticket) {
        var db=database.get();
        if(db.getVersion()!=2 || db.inTransaction())return out(Code.DENIED);
        db.beginTransaction();
        try{
            var r=preview.claimInTransaction(db,ticket);
            if(r==null)return out(Code.DENIED);
            var prior=find(db,r);
            if(prior.code()!=Code.NOT_FOUND)return prior;
            if(firstVersionChanged(db,r) || wouldVoidLinkedMeal(db,r))return out(Code.CONFLICT);
            long sequence=WorkingCorrectionPreview.correctionSequence(db,r.key().profile())+1L;
            if(sequence<1 || sequence>CoreFactLedger.MAX_SAFE)return out(Code.UNAVAILABLE);
            var evt=event(r,sequence);
            db.insertOrThrow("core_correction_event",null,evt);
            var receipt=new ContentValues();
            receipt.put("profile_id",r.key().profile());receipt.put("epoch",r.key().epoch());
            receipt.put("actor",r.key().actor().name());receipt.put("request_id",r.key().requestId());
            receipt.put("fact_id",r.factId());receipt.put("fact_version",2);
            receipt.put("digest",CorrectionCodec.digest(r));
            try {db.insertOrThrow("core_correction_receipt",null,receipt);}
            catch(android.database.sqlite.SQLiteException e){return out(Code.RECEIPT_UNAVAILABLE);}
            var confirmed=find(db,r);
            if(confirmed.code()!=Code.EXISTING || !preview.nativeScope(r))return out(Code.UNAVAILABLE);
            db.setTransactionSuccessful();
            return new Outcome(Code.SAVED,confirmed.receipt());
        }catch(android.database.sqlite.SQLiteException | IllegalArgumentException e){
            return out(Code.UNAVAILABLE);
        }finally{db.endTransaction();}
    }

    Outcome lookup(CorrectionCodec.Request r) {
        if(!preview.nativeScope(r))return out(Code.DENIED);
        var db=database.get();
        if(db.getVersion()!=2 || db.inTransaction())return out(Code.DENIED);
        db.beginTransactionNonExclusive();
        try{
            try(var q=db.rawQuery("SELECT epoch FROM core_profile WHERE profile_id=?",new String[]{r.key().profile()})){
                if(!q.moveToFirst() || q.getLong(0)!=r.key().epoch())return out(Code.DENIED);
            }
            var result=find(db,r);
            return preview.nativeScope(r)?result:out(Code.DENIED);
        }catch(android.database.sqlite.SQLiteException | IllegalArgumentException e){return out(Code.UNAVAILABLE);}
        finally{db.endTransaction();}
    }

    private static boolean firstVersionChanged(SQLiteDatabase db,CorrectionCodec.Request r){
        try(var q=db.rawQuery("SELECT 1 FROM core_correction_event WHERE profile_id=? AND fact_id=? LIMIT 1",
            new String[]{r.key().profile(),r.factId()})){return q.moveToFirst();}
    }
    private static boolean wouldVoidLinkedMeal(SQLiteDatabase db,CorrectionCodec.Request r) {
        if(r.state()!=CorrectionCodec.State.VOIDED || r.kind()!=FactIntent.Kind.MEAL)return false;
        try(var q=db.rawQuery("SELECT 1 FROM core_fact WHERE profile_id=? AND meal_fact_id=? LIMIT 1",
            new String[]{r.key().profile(),r.factId()})){return q.moveToFirst();}
    }
    private static ContentValues event(CorrectionCodec.Request r,long sequence) {
        var e=new ContentValues();
        e.put("profile_id",r.key().profile());e.put("fact_id",r.factId());e.put("fact_version",2);
        e.put("epoch",r.key().epoch());e.put("sequence",sequence);e.put("owner",r.owner().name());
        e.put("kind",r.kind().name());e.put("state",r.state().name());e.put("confirmed_at_utc",r.confirmedAt().toString());
        if(r.state()==CorrectionCodec.State.CONFIRMED) {
            e.put("occurred_at_utc",r.occurredAt().toString());
            WorkingFactPayload.Payload value=r.replacement() instanceof CorrectionCodec.Meal m
                ?new WorkingFactPayload.MealFact(m.payload())
                :new WorkingFactPayload.InjectionFact(((CorrectionCodec.Injection)r.replacement()).payload());
            e.put("payload",WorkingFactPayload.encode(value));
        }
        return e;
    }

    private static Outcome out(Code code){return new Outcome(code,null);}
    private static Outcome find(SQLiteDatabase db,CorrectionCodec.Request r) {
        try(var q=db.rawQuery("SELECT p.fact_id,p.fact_version,p.digest,c.sequence,c.owner,c.kind,c.state,c.occurred_at_utc,c.confirmed_at_utc,c.payload "
             +"FROM core_correction_receipt p JOIN core_correction_event c ON c.profile_id=p.profile_id AND c.fact_id=p.fact_id"
             +" AND c.fact_version=p.fact_version AND c.epoch=p.epoch WHERE p.profile_id=? AND p.epoch=? AND p.actor=? AND p.request_id=?",
             new String[]{r.key().profile(),Long.toString(r.key().epoch()),r.key().actor().name(),r.key().requestId()})){
            if(!q.moveToFirst())return out(Code.NOT_FOUND);
            var receipt=new CorrectionCodec.Receipt(r.key(),q.getString(0),CorrectionCodec.Actor.valueOf(q.getString(4)),
                FactIntent.Kind.valueOf(q.getString(5)),q.getLong(1)-1,q.getLong(1),
                CorrectionCodec.State.valueOf(q.getString(6)),q.getLong(3),q.getString(2));
            if(!CorrectionCodec.matches(r,receipt,r.key().epoch()) || !r.confirmedAt().toString().equals(q.getString(8)))
                return out(Code.CONFLICT);
            if(r.state()==CorrectionCodec.State.CONFIRMED) {
                if(!r.occurredAt().toString().equals(q.getString(7))
                   || !java.util.Arrays.equals(event(r,q.getLong(3)).getAsByteArray("payload"),q.getBlob(9)))
                    return out(Code.CONFLICT);
            } else if(!q.isNull(7) || !q.isNull(9))return out(Code.CONFLICT);
            return new Outcome(Code.EXISTING,receipt);
        }
    }
}
