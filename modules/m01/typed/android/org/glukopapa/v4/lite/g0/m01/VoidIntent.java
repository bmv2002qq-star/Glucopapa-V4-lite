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
import org.glukopapa.v4.lite.wire.FactWire;
import android.util.Base64;

/** One durable synthetic historical correction intent (void or replacement). Recovery is lookup-only. */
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
            var fields=prefs.getAll().keySet();
            var legacy=java.util.Set.of("id","epoch","fact","owner","kind","version","time","digest");
            var replacementFields=new java.util.HashSet<>(legacy);replacementFields.add("packet");
            boolean replacing=fields.equals(replacementFields);
            if(!replacing&&!fields.equals(legacy))throw new IllegalStateException("Invalid pending intent");
            var k=new Key(PROFILE,Actor.M01,prefs.getString("id",null),prefs.getLong("epoch",-1));
            Instant confirmed=Instant.parse(prefs.getString("time",null));
            Replacement payload=null;Instant occurred=null;
            if(replacing){
                String encoded=prefs.getString("packet","");
                if(encoded.length()>((FactWire.MAX_PACKET+2)/3)*4)throw new IllegalStateException("Pending packet limit");
                var decoded=FactWire.decodeRequest(Base64.decode(encoded,Base64.NO_WRAP));
                if(!(decoded instanceof FactWire.Submit wire)||!k.requestId().equals(wire.requestId())||
                    !k.profile().equals(wire.profile())||k.epoch()!=wire.epoch()||!confirmed.equals(wire.confirmed()))
                    throw new IllegalStateException("Pending packet scope");
                payload=payload(wire.payload());occurred=wire.occurred();
                // Check the entire persisted packet, including declared totals, not only the operation digest.
                if(!java.util.Arrays.equals(FactWire.encodeRequest(wire),Base64.decode(encoded,Base64.NO_WRAP)))
                    throw new IllegalStateException("Noncanonical pending packet");
            }
            var r=new Request(k,prefs.getString("fact",null),Actor.valueOf(prefs.getString("owner",null)),
                Kind.valueOf(prefs.getString("kind",null)),prefs.getLong("version",-1),replacing?State.CONFIRMED:State.VOIDED,
                confirmed,occurred,payload);
            if(replacing&&!java.util.Arrays.equals(replacementPacket(r),Base64.decode(prefs.getString("packet",""),Base64.NO_WRAP)))
                throw new IllegalStateException("Pending replacement packet mismatch");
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
            return persist(r);
        }
    }
    private static Replacement payload(FactWire.Payload p){
        if(p instanceof FactWire.MealData m)return new Meal(m.meal());
        if(p instanceof FactWire.InjectionData i)return new Injection(i.injection());
        throw new IllegalArgumentException("Payload");
    }
    private static byte[] replacementPacket(Request r){
        FactWire.Payload p;
        if(r.replacement() instanceof Meal m)p=new FactWire.MealData(m.payload(),m.payload().totals());
        else if(r.replacement() instanceof Injection i)p=new FactWire.InjectionData(i.payload());
        else throw new IllegalArgumentException("Missing replacement");
        return FactWire.encodeRequest(new FactWire.Submit(r.key().requestId(),r.key().profile(),r.key().epoch(),
            r.occurredAt(),r.confirmedAt(),p));
    }
    private Request persist(Request r){
        var edit=prefs.edit().clear().putString("id",r.key().requestId()).putLong("epoch",r.key().epoch()).putString("fact",r.factId())
            .putString("owner",r.owner().name()).putString("kind",r.kind().name()).putLong("version",r.expectedVersion())
            .putString("time",r.confirmedAt().toString()).putString("digest",CorrectionCodec.digest(r));
        if(r.state()==State.CONFIRMED)edit.putString("packet",Base64.encodeToString(replacementPacket(r),Base64.NO_WRAP));
        if(!edit.commit())throw new IllegalStateException("Pending persistence failed");
        return r;
    }
    Request prepareReplacement(CorrectionDetailClient.Detail d,Replacement payload,Instant occurred,Instant now){
        synchronized(LOCK){
            if(pending()!=null)throw new IllegalStateException("Existing pending intent");
            if(!PROFILE.equals(d.profile())||d.state()!=State.CONFIRMED||!d.factId().matches("synthetic-[A-Za-z0-9_-]{1,100}")||
                now.isBefore(d.envelope().confirmed())||now.isBefore(occurred))throw new IllegalArgumentException("Historical fact required");
            var r=new Request(new Key(d.profile(),Actor.M01,"synthetic-"+UUID.randomUUID(),d.epoch()),d.factId(),d.owner(),
                d.kind(),d.version(),State.CONFIRMED,now,occurred,payload);
            return persist(r);
        }
    }
    static Bundle packet(Request r,boolean lookup){
        var b=new Bundle();b.putString("requestId",r.key().requestId());b.putLong("epoch",r.key().epoch());
        if(!lookup){
            b.putString("factId",r.factId());b.putString("owner",r.owner().name());b.putString("kind",r.kind().name());
            b.putLong("expectedVersion",r.expectedVersion());
            if(r.state()==State.VOIDED)b.putString("confirmedAt",r.confirmedAt().toString());
            else b.putByteArray("packet",replacementPacket(r));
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
                Bundle b=context.getContentResolver().call(URI,lookup?"lookup-v1":r.state()==State.VOIDED?"void-v1":"replace-v1",null,packet(r,lookup));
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
