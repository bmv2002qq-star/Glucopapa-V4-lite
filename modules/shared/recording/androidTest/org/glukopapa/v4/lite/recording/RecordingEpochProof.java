package org.glukopapa.v4.lite.recording;
import android.content.Context;
import java.math.BigDecimal;
import java.time.Instant;
import java.nio.file.Files;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.wire.FactWire;
public final class RecordingEpochProof {
    static void check(boolean ok,String s){if(!ok)throw new IllegalStateException(s);}
    public static String run(Context c,String owner,String mode)throws Exception{
        var recording=new HistoricalRecording(c,owner);
        var client=new FixtureIpcClient(c);
        check(client.currentEpoch()==1,"Current epoch");
        Instant t=Instant.parse("2026-01-01T00:00:00Z");
        FactWire.Payload payload;FactIntent.Kind kind;String digest;
        if(owner.equals("M02")){
            var meal=new FactCodec.Meal(List.of(new FactCodec.MealLine("synthetic-row","synthetic-product","synthetic-source","synthetic-v1",FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null))),null);
            payload=new FactWire.MealData(meal,meal.totals());kind=FactIntent.Kind.MEAL;digest=FactCodec.mealDigest(meal,t);
        }else{
            var injection=new FactCodec.Injection("synthetic-med",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,null);
            payload=new FactWire.InjectionData(injection);kind=FactIntent.Kind.INJECTION;digest=FactCodec.injectionDigest(injection,t);
        }
        if(mode.equals("stale")){
            check(!recording.hasPending(),"Empty pointer");
            var stale=recording.record(payload,t,t,0);
            check(stale.status().equals("EPOCH_CHANGED")&&!stale.pending()&&!recording.hasPending(),"Stale form rejected before intent");
            return "stale draft denied before durable intent";
        }
        var prefs=c.getSharedPreferences("g0_recording_pending",0);
        if(mode.equals("pending")){
            check(!recording.hasPending(),"No earlier pending");
            var k=new FactIntent.Key("synthetic-p1",owner,"synthetic-"+java.util.UUID.randomUUID(),0);
            var dir=c.getFilesDir().toPath().resolve("ui-recording-intent");Files.createDirectories(dir);
            var store=new IntentStore(dir);var draft=store.create(k,kind,digest,t);
            store.begin(store.confirm(draft,t),0);
            check(prefs.edit().putString("id",k.requestId()).putLong("epoch",0).commit(),"Pending seed");
        }else if(!mode.equals("recover"))throw new IllegalArgumentException("Mode");
        String id=prefs.getString("id",null);
        var result=recording.recover();
        check(result.pending()&&result.status().equals("UNKNOWN_OUTCOME")&&recording.hasPending(),"Old pending remains unresolved");
        check(recording.record(payload,t,t,1).status().equals("PENDING"),"New submit blocked by pending");
        check(id!=null&&id.equals(prefs.getString("id",null))&&prefs.getLong("epoch",-1)==0,"Original key unchanged");
        return "original epoch pending retained; no replay";
    }
}
