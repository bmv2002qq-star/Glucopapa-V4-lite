package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.time.Instant;
import org.glukopapa.v4.lite.journal.JournalReport.*;

final class CorrectionIpcProof {
    static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.g0.core.correction");
    static Bundle call(Context c,String method,Bundle b){
        var r=c.getContentResolver().call(URI,method,null,b);
        if(r==null)throw new IllegalStateException("No correction response");
        return r;
    }
    static void check(boolean ok,String label){if(!ok)throw new IllegalStateException(label);}
    static Bundle key(){var b=new Bundle();b.putString("requestId","synthetic-ipc-void");b.putLong("epoch",0);return b;}
    static Bundle command(String fact){
        var b=key();b.putString("factId",fact);b.putString("owner","M03");b.putString("kind","INJECTION");
        b.putLong("expectedVersion",2);b.putString("confirmedAt","2026-01-01T00:03:00Z");return b;
    }
    static String run(Context c,String mode,String fact){
        if(mode.equals("disabled")){
            check("DISABLED".equals(call(c,"lookup-v1",key()).getString("status")),"Default-off correction gate");
            return "disabled";
        }
        if(mode.equals("seed")){
            var forged=command(fact);forged.putString("actor","M03");
            check("INVALID_INPUT".equals(call(c,"void-v1",forged).getString("status")),"Forged actor rejected");
            var result=call(c,"void-v1",command(fact));
            check("COMMITTED".equals(result.getString("status"))&&result.getLong("version")==3&&result.getLong("revision")==8&&
                "M01".equals(result.getString("actor"))&&"VOIDED".equals(result.getString("state"))&&fact.equals(result.getString("factId")),"Receipt identity");
            var repeat=call(c,"void-v1",command(fact));
            check(result.getString("digest").equals(repeat.getString("digest"))&&repeat.getLong("revision")==8,"Replay");
            var different=command(fact);different.putString("confirmedAt","2026-01-01T00:04:00Z");
            check("CONFLICT".equals(call(c,"void-v1",different).getString("status")),"Request conflict");
            return result.getString("digest");
        }
        if(mode.equals("verify")){
            var receipt=call(c,"lookup-v1",key());
            check("COMMITTED".equals(receipt.getString("status"))&&fact.equals(receipt.getString("factId"))&&receipt.getLong("revision")==8,"Durable receipt");
            var period=new Period(Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"));
            var snapshot=TypedJournalClient.read(c,period);
            check(snapshot.revision()==8&&snapshot.report().rows().size()==5&&snapshot.report().rapidUnits().knownSum()==null&&
                snapshot.report().rows().stream().filter(x->x.state()==State.VOIDED).count()==2,"Latest void projection");
            return receipt.getString("digest");
        }
        throw new IllegalArgumentException("Unknown mode");
    }
}
