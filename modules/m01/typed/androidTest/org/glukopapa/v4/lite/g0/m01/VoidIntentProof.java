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
        if(mode.equals("submit")){
            var r=intent.pending();check(r!=null&&r.factId().equals(id),"Restart pending identity");
            check(intent.exchange(false).status().equals("COMMITTED")&&intent.pending()==null,"Matched receipt");
            var s=TypedJournalClient.read(c,period);
            check(s.revision()==10&&s.report().rows().stream().filter(x->x.id().equals(id)&&x.state()==State.VOIDED).count()==1,"Void projection");
            return r.key().requestId();
        }
        throw new IllegalArgumentException("Mode");
    }
}
