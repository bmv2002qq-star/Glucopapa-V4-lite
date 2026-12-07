package org.glukopapa.v4.lite.working;

import android.database.sqlite.SQLiteDatabase;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Private V2 reader. Keeps base and projected facts separate. No IPC or treatment semantics. */
final class WorkingCorrectionProjection {
    enum Status { ORIGINAL, AMENDED, VOIDED, DENIED, ABSENT, STALE, DAMAGED }
    record Scope(String profile,long epoch,long factRevision,long correctionSequence){}
    record Entry(String factId,Instant when,WorkingFactPayload.Payload payload){}
    record View(Status status,Entry original,Entry effective,long version){}
    private final SQLiteDatabase db;
    private final Supplier<String> owner;

    WorkingCorrectionProjection(SQLiteDatabase db,Supplier<String> owner){
        this.db=Objects.requireNonNull(db);this.owner=Objects.requireNonNull(owner);
    }
    Scope open(String profile) {
        if(!owns(profile)||db.getVersion()!=2 || db.inTransaction())return null;
        db.beginTransactionNonExclusive();
        try{return owns(profile)?head(profile):null;}
        catch(RuntimeException e){return null;}
        finally{db.endTransaction();}
    }
    View read(Scope opened,String id) {
        if(opened==null || !owns(opened.profile()) || id==null || !id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            || db.getVersion()!=2 || db.inTransaction())return none(Status.DENIED);
        db.beginTransactionNonExclusive();
        try{
            var latest=head(opened.profile());
            if(!opened.equals(latest))return none(Status.STALE);
            var result=readVerified(latest,id);
            return owns(opened.profile())?result:none(Status.DENIED);
        }catch(RuntimeException e){return none(Status.DAMAGED);}
        finally{db.endTransaction();}
    }

    /** Only for an owner-authorized reader already holding this database's snapshot transaction. */
    Scope openPinned(String profile) {
        if(!owns(profile) || db.getVersion()!=2 || !db.inTransaction())return null;
        try{return owns(profile)?head(profile):null;}
        catch(RuntimeException invalid){return null;}
    }

    View readPinned(Scope opened,String id) {
        if(opened==null || !owns(opened.profile()) || id==null || !id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            || db.getVersion()!=2 || !db.inTransaction())return none(Status.DENIED);
        try {
            var exact=head(opened.profile());
            if(!opened.equals(exact))return none(Status.STALE);
            var result=readVerified(exact,id);
            return owns(opened.profile())?result:none(Status.DENIED);
        } catch(RuntimeException invalid){return none(Status.DAMAGED);}
    }

    private View readVerified(Scope open,String id) {
        String profile=open.profile();
        WorkingFactPayload.Payload baseline;
        String role,kind,link;
        Instant occurred;
        try(var q=db.rawQuery("SELECT owner,kind,epoch,revision,request_id,request_digest,occurred_at_utc,confirmed_at_utc,meal_fact_id,payload "
            +"FROM core_fact WHERE profile_id=? AND fact_id=?",new String[]{profile,id})){
            if(!q.moveToFirst())return none(Status.ABSENT);
            role=q.getString(0);kind=q.getString(1);link=q.getString(8);occurred=Instant.parse(q.getString(6));
            byte[] data=q.getBlob(9);baseline=WorkingFactPayload.decode(data);
            if(q.getLong(2)>open.epoch() || q.getLong(3)<1 || q.getLong(3)>open.factRevision() || !validShape(kind,baseline,link))
                return none(Status.DAMAGED);
            var primitive=new CoreFactLedger.Command(new CoreFactLedger.Scope(profile,role,q.getLong(2),q.getString(4)),
                CoreFactLedger.Kind.valueOf(kind),occurred,Instant.parse(q.getString(7)),link,data);
            if(!CoreFactLedger.digest(primitive).equals(q.getString(5)))return none(Status.DAMAGED);
        }
        var original=new Entry(id,occurred,baseline);
        try(var q=db.rawQuery("SELECT e.fact_version,e.epoch,e.sequence,e.owner,e.kind,e.state,e.confirmed_at_utc,e.occurred_at_utc,"
            +"e.payload,p.actor,p.request_id,p.digest,p.epoch FROM core_correction_event e LEFT JOIN core_correction_receipt p "
            +"ON p.profile_id=e.profile_id AND p.fact_id=e.fact_id AND p.fact_version=e.fact_version WHERE e.profile_id=? AND e.fact_id=?",
            new String[]{profile,id})){
            if(!q.moveToFirst())return new View(Status.ORIGINAL,original,original,1);
            if(q.getLong(0)!=2 || q.isNull(12) || q.getLong(1)!=q.getLong(12) || q.getLong(1)>open.epoch()
                || q.getLong(2)<1 || q.getLong(2)>open.correctionSequence() || !role.equals(q.getString(3))
                || !kind.equals(q.getString(4)) || !"M01".equals(q.getString(9)))return none(Status.DAMAGED);
            var state=CorrectionCodec.State.valueOf(q.getString(5));
            var when=state==CorrectionCodec.State.VOIDED?null:Instant.parse(q.getString(7));
            var typed=state==CorrectionCodec.State.VOIDED?null:WorkingFactPayload.decode(q.getBlob(8));
            CorrectionCodec.Replacement replacement=null;
            if(typed!=null) {
                if(!validShape(kind,typed,link))return none(Status.DAMAGED);
                if(typed instanceof WorkingFactPayload.MealFact meal)replacement=new CorrectionCodec.Meal(meal.meal());
                else replacement=new CorrectionCodec.Injection(((WorkingFactPayload.InjectionFact)typed).injection());
            } else {
                if(!q.isNull(7) || !q.isNull(8))return none(Status.DAMAGED);
                if(kind.equals("MEAL"))try(var assigned=db.rawQuery("SELECT 1 FROM core_fact WHERE profile_id=? AND meal_fact_id=? LIMIT 1",
                    new String[]{profile,id})){if(assigned.moveToFirst())return none(Status.DAMAGED);}
            }
            var request=new CorrectionCodec.Request(new CorrectionCodec.Key(profile,CorrectionCodec.Actor.M01,q.getString(10),q.getLong(12)),
                id,CorrectionCodec.Actor.valueOf(role),FactIntent.Kind.valueOf(kind),1,state,
                Instant.parse(q.getString(6)),when,replacement);
            if(!CorrectionCodec.digest(request).equals(q.getString(11)) || q.moveToNext())return none(Status.DAMAGED);
            return typed==null?new View(Status.VOIDED,original,null,2):new View(Status.AMENDED,original,new Entry(id,when,typed),2);
        }
    }

    private Scope head(String profile){
        try(var q=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{profile})){
            return q.moveToFirst()?new Scope(profile,q.getLong(0),q.getLong(1),
                WorkingCorrectionPreview.correctionSequence(db,profile)):null;
        }
    }
    private boolean owns(String profile){return profile!=null&&profile.equals(owner.get());}
    private static boolean validShape(String kind,WorkingFactPayload.Payload value,String link){
        return ("MEAL".equals(kind) && value instanceof WorkingFactPayload.MealFact && link==null)
            || ("INJECTION".equals(kind) && value instanceof WorkingFactPayload.InjectionFact i
                   && Objects.equals(link,i.injection().mealFactId()));
    }
    private static View none(Status status){return new View(status,null,null,0);}
}
