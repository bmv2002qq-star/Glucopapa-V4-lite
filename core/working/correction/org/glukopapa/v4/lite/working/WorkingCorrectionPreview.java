package org.glukopapa.v4.lite.working;

import android.database.sqlite.SQLiteDatabase;
import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Unwired read-only V1 preview. A passing preview is not permission to write on another connection. */
final class WorkingCorrectionPreview {
    private static final long MAX_AGE_MS=120_000;
    enum Status { MATCHED_FOR_PREVIEW_ONLY, NO_ACTIVE_SCOPE, TARGET_UNAVAILABLE, STALE, EXPIRED, CLOSED }
    private record Fact(String id,String digest,long revision,Instant occurredAt,WorkingFactPayload.Payload payload) {}
    private record Snapshot(CoreFactLedger.Head head,long correctionSequence,Fact fact) {}
    private final Supplier<SQLiteDatabase> database;
    private final Supplier<String> localOwner;
    private final LongSupplier elapsed;

    static final class Ticket implements AutoCloseable {
        private final WorkingCorrectionPreview origin;
        private final CoreFactLedger.Head head;
        private final long start,correctionSequence;
        private final String factDigest,requestDigest;
        private WorkingFactPayload.Payload original;
        private CorrectionCodec.Request request;
        private Ticket(WorkingCorrectionPreview origin,Snapshot snapshot,long start,CorrectionCodec.Request request) {
            this.origin=origin;this.head=snapshot.head();this.start=start;this.correctionSequence=snapshot.correctionSequence();
            this.factDigest=snapshot.fact().digest();this.original=snapshot.fact().payload();
            this.requestDigest=CorrectionCodec.digest(request);this.request=request;
        }
        synchronized String originalDigest(){return request==null?null:factDigest;}
        synchronized WorkingFactPayload.Payload original(){return request==null?null:original;}
        @Override public synchronized void close(){request=null;original=null;}
    }
    record Preparation(Status status,Ticket ticket) {}

    WorkingCorrectionPreview(CoreFactLedger ledger,Supplier<String> localOwner,LongSupplier elapsed) {
        this(Objects.requireNonNull(ledger)::getWritableDatabase,localOwner,elapsed);
    }
    WorkingCorrectionPreview(Supplier<SQLiteDatabase> database,Supplier<String> localOwner,LongSupplier elapsed) {
        this.database=Objects.requireNonNull(database);this.localOwner=Objects.requireNonNull(localOwner);
        this.elapsed=Objects.requireNonNull(elapsed);
    }

    Preparation prepare(CorrectionCodec.Request request) {
        return prepare(request,null,0L);
    }

    Preparation prepare(CorrectionCodec.Request request,CoreFactLedger.Head expected,long sequence) {
        if(!nativeScope(request))return new Preparation(Status.NO_ACTIVE_SCOPE,null);
        var snapshot=read(database.get(),request);
        if(snapshot==null || !permittedPreview(request,snapshot.fact()))
            return new Preparation(Status.TARGET_UNAVAILABLE,null);
        if(!nativeScope(request) || snapshot.head().epoch()!=request.key().epoch()
            || expected!=null && (!expected.equals(snapshot.head()) || sequence!=snapshot.correctionSequence()))
            return new Preparation(Status.STALE,null);
        return new Preparation(Status.MATCHED_FOR_PREVIEW_ONLY,new Ticket(this,snapshot,elapsed.getAsLong(),request));
    }

    private record Checked(Status status,CorrectionCodec.Request request) {}
    Status finishPreview(Ticket ticket) { return take(ticket,database.get()).status(); }
    CorrectionCodec.Request claimInTransaction(SQLiteDatabase db,Ticket ticket) {
        if(!db.inTransaction() || db!=database.get() || db.getVersion()!=2)
            throw new IllegalStateException("Claim requires the same V2 write transaction");
        return take(ticket,db).request();
    }

    private Checked take(Ticket ticket,SQLiteDatabase db) {
        if(ticket==null || ticket.origin!=this)return new Checked(Status.CLOSED,null);
        CorrectionCodec.Request request;
        synchronized(ticket){request=ticket.request;ticket.close();}
        if(request==null)return new Checked(Status.CLOSED,null);
        long now=elapsed.getAsLong();
        if(now<ticket.start || now-ticket.start>=MAX_AGE_MS)return new Checked(Status.EXPIRED,null);
        if(!nativeScope(request))return new Checked(Status.NO_ACTIVE_SCOPE,null);
        var current=read(db,request);
        if(current==null || !ticket.head.equals(current.head()) || ticket.correctionSequence!=current.correctionSequence()
            || !ticket.factDigest.equals(current.fact().digest()) || !permittedPreview(request,current.fact())
            || !ticket.requestDigest.equals(CorrectionCodec.digest(request)))
            return new Checked(Status.STALE,null);
        return nativeScope(request)?new Checked(Status.MATCHED_FOR_PREVIEW_ONLY,request):new Checked(Status.NO_ACTIVE_SCOPE,null);
    }

    boolean nativeScope(CorrectionCodec.Request r) {
        return r!=null && r.key().actor()==CorrectionCodec.Actor.M01 && r.expectedVersion()==1
            && Objects.equals(localOwner.get(),r.key().profile())
            && r.factId().matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    }

    private static boolean permittedPreview(CorrectionCodec.Request request,Fact fact) {
        if(request.replacement() instanceof CorrectionCodec.Meal correction) {
            return fact.payload() instanceof WorkingFactPayload.MealFact recorded
                && fact.occurredAt().equals(request.occurredAt())
                && amountOnly(recorded.meal(),correction.payload());
        }
        // Injection replacement in this V2 trial may change only the amount of the recorded fact.
        // prepare() and the actual writer's in-transaction claim both call this exact policy.
        if(request.replacement() instanceof CorrectionCodec.Injection correction) {
            if(!(fact.payload() instanceof WorkingFactPayload.InjectionFact recorded))return false;
            var before=recorded.injection();
            var after=correction.payload();
            return fact.occurredAt().equals(request.occurredAt())
                && before.medicationId().equals(after.medicationId())
                && before.insulinClass()==after.insulinClass()
                && Objects.equals(before.mealFactId(),after.mealFactId())
                && before.recordedUnits().compareTo(after.recordedUnits())!=0;
        }
        return true;
    }

    private static final String CATALOG_SOURCE="USER_CATALOG:";

    static boolean editableManualRow(FactCodec.MealLine row) {
        var n=row.nutrients();
        return "manual".equals(row.source()) && n.carbsG()==null && n.proteinG()==null
            && n.fatG()==null && n.kcal()==null;
    }

    static boolean editableManualMeal(FactCodec.Meal meal) {
        if(meal==null || meal.planId()!=null || meal.items().isEmpty() || meal.items().size()>8)return false;
        int manual=0;
        for(var row:meal.items()){
            if(editableManualRow(row))manual++;
            else if(!row.source().startsWith(CATALOG_SOURCE) || row.source().length()==CATALOG_SOURCE.length())return false;
        }
        return manual>0;
    }

    static boolean amountOnly(FactCodec.Meal before,FactCodec.Meal after) {
        if(!editableManualMeal(before) || !editableManualMeal(after)
            || before.items().size()!=after.items().size())return false;
        // FactCodec sorts canonical rows by ID. Unchanged rows, including the frozen
        // label-backed rows, keep all fields; only one unknown-nutrition manual amount may differ.
        int changed=0;
        for(int i=0;i<before.items().size();i++){
            var a=before.items().get(i);
            var b=after.items().get(i);
            if(!a.rowId().equals(b.rowId()) || !a.productId().equals(b.productId())
                || !a.source().equals(b.source()) || !a.version().equals(b.version())
                || a.unit()!=b.unit() || !a.nutrients().equals(b.nutrients()))return false;
            if(a.portion().compareTo(b.portion())!=0 && (!editableManualRow(a) || ++changed>1))return false;
        }
        return changed==1;
    }

    private Snapshot read(SQLiteDatabase db,CorrectionCodec.Request r) {
        boolean ownsTransaction=!db.inTransaction();
        if(ownsTransaction)db.beginTransactionNonExclusive();
        try {
            var profile=r.key().profile();
            var head=readHead(db,profile);
            if(head==null)return null;
            try(var q=db.rawQuery("SELECT revision,owner,kind,request_id,epoch,occurred_at_utc,confirmed_at_utc,"
                    +"meal_fact_id,payload,request_digest FROM core_fact WHERE profile_id=? AND fact_id=?",
                    new String[]{profile,r.factId()})){
                if(!q.moveToFirst() || !r.owner().name().equals(q.getString(1))
                    || !r.kind().name().equals(q.getString(2)) || q.getLong(0)<1 || q.getLong(0)>head.revision()
                    || q.getLong(4)>head.epoch())return null;
                var kind=CoreFactLedger.Kind.valueOf(q.getString(2));
                var link=q.getString(7);
                var bytes=q.getBlob(8);
                var data=WorkingFactPayload.decode(bytes);
                if((r.kind()==FactIntent.Kind.MEAL && !(data instanceof WorkingFactPayload.MealFact))
                    || (r.kind()==FactIntent.Kind.INJECTION && (!(data instanceof WorkingFactPayload.InjectionFact i)
                        || !Objects.equals(link,i.injection().mealFactId()))))return null;
                Instant occurred=Instant.parse(q.getString(5));
                var base=new CoreFactLedger.Command(new CoreFactLedger.Scope(profile,q.getString(1),q.getLong(4),q.getString(3)),
                    kind,occurred,Instant.parse(q.getString(6)),link,bytes);
                String digest=CoreFactLedger.digest(base);
                if(!digest.equals(q.getString(9)))return null;
                return new Snapshot(head,correctionSequence(db,profile),new Fact(r.factId(),digest,q.getLong(0),occurred,data));
            }
        } catch(RuntimeException invalid) {
            return null;
        } finally {if(ownsTransaction)db.endTransaction();}
    }
    static long correctionSequence(SQLiteDatabase db,String profile) {
        if(db.getVersion()==1)return 0;
        if(db.getVersion()!=2)throw new IllegalStateException("Correction schema unverified");
        try(var q=db.rawQuery("SELECT COALESCE(MAX(sequence),0) FROM core_correction_event WHERE profile_id=?",new String[]{profile})){
            if(!q.moveToFirst())throw new IllegalStateException("Missing sequence");
            return q.getLong(0);
        }
    }

    private static CoreFactLedger.Head readHead(SQLiteDatabase db,String profile) {
        try(var q=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{profile})){
            return q.moveToFirst()?new CoreFactLedger.Head(q.getLong(0),q.getLong(1)):null;
        }
    }
}
