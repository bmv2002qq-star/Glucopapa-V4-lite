package org.glukopapa.v4.lite.working;

import android.database.sqlite.SQLiteDatabase;
import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Unwired read-only V1 preview. A passing preview is not permission to write on another connection. */
final class WorkingCorrectionPreview {
    private static final long MAX_AGE_MS=120_000;
    enum Status { MATCHED_FOR_PREVIEW_ONLY, NO_ACTIVE_SCOPE, TARGET_UNAVAILABLE, STALE, EXPIRED, CLOSED }
    private record Fact(String id,String digest,long revision,WorkingFactPayload.Payload payload) {}
    private record Snapshot(CoreFactLedger.Head head,Fact fact) {}
    private final CoreFactLedger ledger;
    private final Supplier<String> localOwner;
    private final LongSupplier elapsed;

    static final class Ticket implements AutoCloseable {
        private final WorkingCorrectionPreview origin;
        private final CoreFactLedger.Head head;
        private final long start;
        private final String factDigest,requestDigest;
        private final WorkingFactPayload.Payload original;
        private CorrectionCodec.Request request;
        private Ticket(WorkingCorrectionPreview origin,Snapshot snapshot,long start,CorrectionCodec.Request request) {
            this.origin=origin;this.head=snapshot.head();this.start=start;
            this.factDigest=snapshot.fact().digest();this.original=snapshot.fact().payload();
            this.requestDigest=CorrectionCodec.digest(request);this.request=request;
        }
        synchronized String originalDigest(){return request==null?null:factDigest;}
        synchronized WorkingFactPayload.Payload original(){return request==null?null:original;}
        @Override public synchronized void close(){request=null;}
    }
    record Preparation(Status status,Ticket ticket) {}

    WorkingCorrectionPreview(CoreFactLedger ledger,Supplier<String> localOwner,LongSupplier elapsed) {
        this.ledger=Objects.requireNonNull(ledger);this.localOwner=Objects.requireNonNull(localOwner);
        this.elapsed=Objects.requireNonNull(elapsed);
    }

    Preparation prepare(CorrectionCodec.Request request) {
        if(!nativeScope(request))return new Preparation(Status.NO_ACTIVE_SCOPE,null);
        var snapshot=read(request);
        if(snapshot==null || !permittedPreview(request,snapshot.fact()))
            return new Preparation(Status.TARGET_UNAVAILABLE,null);
        if(!nativeScope(request) || snapshot.head().epoch()!=request.key().epoch())
            return new Preparation(Status.STALE,null);
        return new Preparation(Status.MATCHED_FOR_PREVIEW_ONLY,new Ticket(this,snapshot,elapsed.getAsLong(),request));
    }

    Status finishPreview(Ticket ticket) {
        if(ticket==null || ticket.origin!=this)return Status.CLOSED;
        CorrectionCodec.Request request;
        synchronized(ticket){request=ticket.request;ticket.request=null;}
        if(request==null)return Status.CLOSED;
        long now=elapsed.getAsLong();
        if(now<ticket.start || now-ticket.start>=MAX_AGE_MS)return Status.EXPIRED;
        if(!nativeScope(request))return Status.NO_ACTIVE_SCOPE;
        var current=read(request);
        if(current==null || !ticket.head.equals(current.head()) || !ticket.factDigest.equals(current.fact().digest())
            || !permittedPreview(request,current.fact()) || !ticket.requestDigest.equals(CorrectionCodec.digest(request)))
            return Status.STALE;
        return nativeScope(request)?Status.MATCHED_FOR_PREVIEW_ONLY:Status.NO_ACTIVE_SCOPE;
    }

    private boolean nativeScope(CorrectionCodec.Request r) {
        return r!=null && r.key().actor()==CorrectionCodec.Actor.M01 && r.expectedVersion()==1
            && Objects.equals(localOwner.get(),r.key().profile())
            && r.factId().matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    }

    private static boolean permittedPreview(CorrectionCodec.Request request,Fact fact) {
        // Keep link edits out of this typed proof until separately validated with the history migration.
        if(fact.payload() instanceof WorkingFactPayload.InjectionFact i
            && request.replacement() instanceof CorrectionCodec.Injection j)
            return Objects.equals(i.injection().mealFactId(),j.payload().mealFactId());
        return true;
    }

    private Snapshot read(CorrectionCodec.Request r) {
        var db=ledger.getWritableDatabase();
        db.beginTransactionNonExclusive();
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
                var base=new CoreFactLedger.Command(new CoreFactLedger.Scope(profile,q.getString(1),q.getLong(4),q.getString(3)),
                    kind,Instant.parse(q.getString(5)),Instant.parse(q.getString(6)),link,bytes);
                String digest=CoreFactLedger.digest(base);
                if(!digest.equals(q.getString(9)))return null;
                return new Snapshot(head,new Fact(r.factId(),digest,q.getLong(0),data));
            }
        } catch(RuntimeException invalid) {
            return null;
        } finally {db.endTransaction();}
    }
    private static CoreFactLedger.Head readHead(SQLiteDatabase db,String profile) {
        try(var q=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{profile})){
            return q.moveToFirst()?new CoreFactLedger.Head(q.getLong(0),q.getLong(1)):null;
        }
    }
}
