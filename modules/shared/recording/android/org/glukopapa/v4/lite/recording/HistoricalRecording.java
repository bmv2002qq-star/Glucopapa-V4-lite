package org.glukopapa.v4.lite.recording;
import android.content.Context;
import android.content.SharedPreferences;
import java.nio.file.Files;
import java.time.Instant;
import java.util.UUID;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.wire.FactWire;

/** Debug-only confirmed synthetic recording. Pending metadata never triggers automatic submission. */
public final class HistoricalRecording {
    private static final Object LOCK=new Object();
    private static final String PROFILE="synthetic-p1";
    private final Context context;
    private final String owner;
    private final SharedPreferences pointer;
    public record Result(String status,String factId,boolean pending){}
    public HistoricalRecording(Context c,String module){
        context=c.getApplicationContext();
        if(!("M02".equals(module)||"M03".equals(module))||!context.getPackageName().equals("org.glukopapa.v4.lite.g0."+module.toLowerCase(java.util.Locale.ROOT)))
            throw new IllegalArgumentException("Module scope");
        owner=module;pointer=context.getSharedPreferences("g0_recording_pending",0);
    }
    private IntentStore store()throws java.io.IOException{
        var dir=context.getFilesDir().toPath().resolve("ui-recording-intent");Files.createDirectories(dir);return new IntentStore(dir);
    }
    private FactIntent.Key key(){
        if(pointer.getAll().isEmpty())return null;
        if(!pointer.getAll().keySet().equals(java.util.Set.of("id","epoch")))throw new IllegalStateException("Invalid pointer");
        String id=pointer.getString("id","");
        if(!id.matches("synthetic-[a-f0-9-]{36}"))throw new IllegalStateException("Invalid pending ID");
        return new FactIntent.Key(PROFILE,owner,id,pointer.getLong("epoch",-1));
    }
    public boolean hasPending(){synchronized(LOCK){return key()!=null;}}
    private Result unknown(){return new Result("UNKNOWN_OUTCOME",null,true);}
    private Result clear(String status,String id){
        return pointer.edit().clear().commit()?new Result(status,id,false):unknown();
    }
    public long currentEpoch(){synchronized(LOCK){return new FixtureIpcClient(context).currentEpoch();}}
    // Legacy test helper is deliberately pinned to zero. UI must provide its original read epoch.
    public Result record(FactWire.Payload payload,Instant occurred,Instant confirmed){return record(payload,occurred,confirmed,0);}
    public Result record(FactWire.Payload payload,Instant occurred,Instant confirmed,long expectedEpoch){
        synchronized(LOCK){
            if(key()!=null)return new Result("PENDING",null,true);
            FactIntent.Kind kind;String digest;
            if(owner.equals("M02")&&payload instanceof FactWire.MealData m){
                kind=FactIntent.Kind.MEAL;digest=FactCodec.mealDigest(m.meal(),occurred);
            }else if(owner.equals("M03")&&payload instanceof FactWire.InjectionData i){
                kind=FactIntent.Kind.INJECTION;digest=FactCodec.injectionDigest(i.injection(),occurred);
            }else throw new IllegalArgumentException("Wrong payload");
            if(confirmed.isBefore(occurred))throw new IllegalArgumentException("Future event");
            // Do not create a new durable intent for a draft captured before a restore.
            try{if(expectedEpoch<0||currentEpoch()!=expectedEpoch)return new Result("EPOCH_CHANGED",null,false);}
            catch(RuntimeException e){return new Result("NOT_AVAILABLE",null,false);}
            var k=new FactIntent.Key(PROFILE,owner,"synthetic-"+UUID.randomUUID(),expectedEpoch);
            var request=new FactWire.Submit(k.requestId(),k.profile(),k.epoch(),occurred,confirmed,payload);
            FactWire.encodeRequest(request);
            try{
                var store=store();
                // Persist discoverable pointer before any write is attempted at CORE.
                if(!pointer.edit().putString("id",k.requestId()).putLong("epoch",k.epoch()).commit())return unknown();
                var draft=store.create(k,kind,digest,occurred);
                var start=store.begin(store.confirm(draft,confirmed),k.epoch());
                return resolve(store,start,new FixtureIpcClient(context).exchange(request));
            }catch(Exception e){return unknown();}
        }
    }
    private Result resolve(IntentStore store,FactIntent.Intent start,FactWire.Response response)throws java.io.IOException{
        if(response instanceof FactWire.Committed c&&c.receipt().version()==1&&c.receipt().factId().startsWith("synthetic-")){
            var resolved=store.resolve(start,c.receipt(),start.key().epoch());
            if(resolved.phase()==FactIntent.Phase.RECORDED)return clear("COMMITTED",resolved.recordedFactId());
        }
        return new Result(response instanceof FactWire.Error e?e.code().name():"UNKNOWN_OUTCOME",null,true);
    }
    public Result recover(){
        synchronized(LOCK){
            try{
                var k=key();if(k==null)return new Result("NONE",null,false);
                var store=store();var i=store.recover(k);
                if(i==null)return unknown();
                if(i.phase()==FactIntent.Phase.RECORDED){
                    // A locally saved receipt from an old generation is not a current CORE receipt.
                    if(currentEpoch()!=k.epoch())return unknown();
                    return clear("COMMITTED",i.recordedFactId());
                }
                if(i.phase()==FactIntent.Phase.DRAFT||i.phase()==FactIntent.Phase.CANCELLED)return unknown();
                return resolve(store,i,new FixtureIpcClient(context).exchange(new FactWire.Lookup(k.requestId(),k.profile(),k.epoch())));
            }catch(Exception e){return unknown();}
        }
    }
}
