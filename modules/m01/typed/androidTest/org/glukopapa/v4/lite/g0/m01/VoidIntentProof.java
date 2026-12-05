package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import java.time.Instant;
import org.glukopapa.v4.lite.journal.JournalReport.*;
final class VoidIntentProof {
    static void check(boolean ok,String label){if(!ok)throw new IllegalStateException(label);}
    static String run(Context c,String mode,String id){
        var intent=new VoidIntent(c);
        var period=new Period(Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"));
        if(mode.equals("prepare")){
            var s=TypedJournalClient.read(c,period);
            var fact=s.report().rows().stream().filter(x->x.id().equals(id)).findFirst().orElseThrow();
            var r=intent.prepare(s.profile(),s.epoch(),fact,Instant.parse("2026-01-01T00:05:00Z"));
            check(intent.pending().equals(r),"Durable prepare");
            check(intent.exchange(true).status().equals("NOT_AVAILABLE"),"Lookup must not submit");
            check(TypedJournalClient.read(c,period).revision()==9,"No write on lookup");
            return r.key().requestId();
        }
        if(mode.equals("lostReceipt")){
            var r=intent.pending();check(r!=null&&r.factId().equals(id),"Restart pending identity");
            // Commit at CORE, deliberately leave the durable local intent unresolved.
            var b=new android.os.Bundle();
            b.putString("requestId",r.key().requestId());b.putLong("epoch",r.key().epoch());
            b.putString("factId",r.factId());b.putString("owner",r.owner().name());b.putString("kind",r.kind().name());
            b.putLong("expectedVersion",r.expectedVersion());b.putString("confirmedAt",r.confirmedAt().toString());
            var receipt=CorrectionIpcProof.call(c,"void-v1",b);
            check("COMMITTED".equals(receipt.getString("status"))&&intent.pending().equals(r),"Lost local receipt");
            return r.key().requestId();
        }
        if(mode.equals("recover")){
            var r=intent.pending();check(r!=null&&r.factId().equals(id),"Restart pending identity");
            check(intent.exchange(true).status().equals("COMMITTED")&&intent.pending()==null,"Matched receipt by lookup");
            var s=TypedJournalClient.read(c,period);
            check(s.revision()==10&&s.report().rows().stream().filter(x->x.id().equals(id)&&x.state()==State.VOIDED).count()==1,"Void projection");
            return r.key().requestId();
        }
        throw new IllegalArgumentException("Mode");
    }
}
