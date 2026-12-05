package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import java.time.Instant;
import java.util.UUID;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.journal.JournalReport;

/** One durable synthetic historical void intent. Recovery is lookup-only. */
final class VoidIntent {
    static final String PREFS="g0_pending_void";
    private static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.g0.core.correction");
    private static final String PROFILE="synthetic-p1";
    private static final Object LOCK=new Object();
    private final Context context;
    private final SharedPreferences prefs;
    VoidIntent(Context c){context=c.getApplicationContext();prefs=context.getSharedPreferences(PREFS,0);}
    record Outcome(String status,boolean pending){}
    Request pending(){
        synchronized(LOCK){
            if(prefs.getAll().isEmpty())return null;
            if(!prefs.getAll().keySet().equals(java.util.Set.of("id","epoch","fact","owner","kind","version","time","digest")))
                throw new IllegalStateException("Invalid pending intent");
            var k=new Key(PROFILE,Actor.M01,prefs.getString("id",null),prefs.getLong("epoch",-1));
            var r=new Request(k,prefs.getString("fact",null),Actor.valueOf(prefs.getString("owner",null)),
                Kind.valueOf(prefs.getString("kind",null)),prefs.getLong("version",-1),State.VOIDED,
                Instant.parse(prefs.getString("time",null)),null,null);
            if(!CorrectionCodec.digest(r).equals(prefs.getString("digest",null)))throw new IllegalStateException("Pending digest mismatch");
            return r;
        }
    }
    Request prepare(String profile,long epoch,JournalReport.Fact fact,Instant now){
        synchronized(LOCK){
            if(pending()!=null)throw new IllegalStateException("Existing pending intent");
            if(!PROFILE.equals(profile)||!profile.equals(fact.profile())||fact.state()!=JournalReport.State.CONFIRMED||
                fact.payload() instanceof JournalReport.Cgm||!fact.id().matches("synthetic-[A-Za-z0-9_-]{1,100}")||
                now.isBefore(fact.occurred()))throw new IllegalArgumentException("Historical fact required");
            boolean meal=fact.payload() instanceof JournalReport.Meal;
            var r=new Request(new Key(profile,Actor.M01,"synthetic-"+UUID.randomUUID(),epoch),fact.id(),
                meal?Actor.M02:Actor.M03,meal?Kind.MEAL:Kind.INJECTION,fact.version(),State.VOIDED,now,null,null);
            if(!prefs.edit().putString("id",r.key().requestId()).putLong("epoch",epoch).putString("fact",r.factId())
                .putString("owner",r.owner().name()).putString("kind",r.kind().name()).putLong("version",r.expectedVersion())
                .putString("time",now.toString()).putString("digest",CorrectionCodec.digest(r)).commit())
                throw new IllegalStateException("Pending persistence failed");
            return r;
        }
    }
    private static Bundle packet(Request r,boolean lookup){
        var b=new Bundle();b.putString("requestId",r.key().requestId());b.putLong("epoch",r.key().epoch());
        if(!lookup){
            b.putString("factId",r.factId());b.putString("owner",r.owner().name());b.putString("kind",r.kind().name());
            b.putLong("expectedVersion",r.expectedVersion());b.putString("confirmedAt",r.confirmedAt().toString());
        }
        return b;
    }
    private static boolean matches(Request r,Bundle b){
        try{
            var k=new Key(b.getString("profile"),Actor.valueOf(b.getString("actor")),b.getString("requestId"),b.getLong("epoch",-1));
            var receipt=new Receipt(k,b.getString("factId"),Actor.valueOf(b.getString("owner")),Kind.valueOf(b.getString("kind")),
                b.getLong("previousVersion",-1),b.getLong("version",-1),State.valueOf(b.getString("state")),
                b.getLong("revision",-1),b.getString("digest"));
            return CorrectionCodec.matches(r,receipt,r.key().epoch());
        }catch(RuntimeException e){return false;}
    }
    Outcome exchange(boolean lookup){
        synchronized(LOCK){
            Request r=pending();
            if(r==null)return new Outcome("NONE",false);
            try{
                Bundle b=context.getContentResolver().call(URI,lookup?"lookup-v1":"void-v1",null,packet(r,lookup));
                if(b==null)return new Outcome("UNKNOWN_OUTCOME",true);
                String status=b.getString("status","");
                if("COMMITTED".equals(status)){
                    if(!matches(r,b))return new Outcome("UNKNOWN_OUTCOME",true);
                    if(!prefs.edit().clear().commit())return new Outcome("UNKNOWN_OUTCOME",true);
                    return new Outcome("COMMITTED",false);
                }
                // An unresolved request is never silently replaced by another request.
                return new Outcome(java.util.Set.of("DISABLED","DENIED","NOT_AVAILABLE","CONFLICT","INVALID_INPUT").contains(status)?
                    status:"UNKNOWN_OUTCOME",true);
            }catch(RuntimeException e){return new Outcome("UNKNOWN_OUTCOME",true);}
        }
    }
}
