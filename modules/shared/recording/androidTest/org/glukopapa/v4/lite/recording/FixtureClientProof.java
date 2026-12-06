package org.glukopapa.v4.lite.recording;

import android.content.Context;
import java.math.BigDecimal;
import java.time.Instant;
import java.nio.file.Path;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.wire.FactWire;

public final class FixtureClientProof {
    private static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    private static final String PROFILE="synthetic-p1";
    private static void check(boolean b,String why){if(!b)throw new IllegalStateException(why);}
    private static BigDecimal n(String x){return new BigDecimal(x);}
    private static FactWire.Submit submit(String module,String link){
        if(module.equals("M02")){
            var rows=List.of(
                new FactCodec.MealLine("synthetic-a","synthetic-product-a","synthetic-source","synthetic-v1",FactCodec.Unit.G,n("1"),new FactCodec.Nutrients(n("0.1"),null,n("0"),null)),
                new FactCodec.MealLine("synthetic-b","synthetic-product-b","synthetic-source","synthetic-v1",FactCodec.Unit.ML,n("2"),new FactCodec.Nutrients(null,null,n("0"),null)));
            var m=new FactCodec.Meal(rows,null);
            return new FactWire.Submit("synthetic-meal",PROFILE,0,T,T,new FactWire.MealData(m,m.totals()));
        }
        return new FactWire.Submit("synthetic-injection",PROFILE,0,T,T,new FactWire.InjectionData(new FactCodec.Injection("synthetic-med",FactCodec.InsulinClass.RAPID,n("1"),link)));
    }
    public static String run(Context context,String module,String mode,String link)throws Exception{
        var ipc=new FixtureIpcClient(context);
        var request=submit(module,link);
        var key=new FactIntent.Key(PROFILE,module,request.requestId(),0);
        if(mode.equals("disabled")){
            check(ipc.exchange(new FactWire.Lookup(request.requestId(),PROFILE,0)).equals(new FactWire.Error(FactWire.Code.DISABLED)),"Expected disabled");
            return "disabled";
        }
        if(mode.equals("denied")){
            try{ipc.exchange(new FactWire.Lookup(request.requestId(),PROFILE,0));}
            catch(SecurityException e){return "denied";}
            throw new IllegalStateException("Foreign caller accepted");
        }
        if(mode.startsWith("settings")){
            var uri=android.net.Uri.parse("content://org.glukopapa.v4.lite.g0.core.typed");
            var b=context.getContentResolver().call(uri,"settings-status-v1",null,new android.os.Bundle());
            if(module.equals("M03")){
                check(b.size()==1&&"DENIED".equals(b.getString("status")),"M03 settings denied");return "settings denied";
            }
            if(mode.equals("settingsDisabled")){
                check(b.size()==1&&"DISABLED".equals(b.getString("status")),"Disabled settings");return "settings disabled";
            }
            if(mode.equals("settingsMissing")){
                check(b.size()==1&&"NOT_AVAILABLE".equals(b.getString("status")),"Missing fixture");return "settings missing";
            }
            boolean present=mode.equals("settingsPresent");
            check(b.keySet().equals(java.util.Set.of("status","scope","profile","epoch","revision","settingsVersion","recordStatus","evidence"))&&
                "UNKNOWN".equals(b.getString("status"))&&"TEST".equals(b.getString("scope"))&&PROFILE.equals(b.getString("profile"))&&
                b.getLong("epoch")==0&&b.getLong("revision")== (present?3:0)&&b.getLong("settingsVersion")== (present?1:0)&&
                (present?"RECORDED":"ABSENT").equals(b.getString("recordStatus"))&&"SETTINGS_NOT_PROVEN".equals(b.getString("evidence")),"Settings metadata");
            var forged=new android.os.Bundle();forged.putString("profile","synthetic-p2");
            var bad=context.getContentResolver().call(uri,"settings-status-v1",null,forged);
            check(bad.size()==1&&"INVALID_INPUT".equals(bad.getString("status")),"Settings spoof");
            return "settings metadata only";
        }
        if(mode.equals("negative")){
            try(android.database.Cursor ignored=context.getContentResolver().query(android.net.Uri.parse("content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot"),null,null,null,null)){
                throw new IllegalStateException("Recording module accessed journal port");
            }catch(SecurityException expected){}
            var other=submit(module.equals("M02")?"M03":"M02",link);
            check(ipc.exchange(other).equals(new FactWire.Error(FactWire.Code.DENIED)),"Wrong port");
            check(ipc.exchange(new FactWire.Lookup(request.requestId(),"synthetic-p2",0)).equals(new FactWire.Error(FactWire.Code.DENIED)),"Wrong profile");
            check(ipc.exchangeBytes(new byte[]{0}).equals(new FactWire.Error(FactWire.Code.INVALID_INPUT)),"Malformed packet");
            return "negative";
        }
        Path dir=context.getFilesDir().toPath().resolve("fixture-intent");
        java.nio.file.Files.createDirectories(dir);
        var store=new IntentStore(dir);
        if(mode.equals("submit")){
            String draft;FactIntent.Kind kind;
            if(request.payload() instanceof FactWire.MealData m){draft=FactCodec.mealDigest(m.meal(),T);kind=FactIntent.Kind.MEAL;}
            else {draft=FactCodec.injectionDigest(((FactWire.InjectionData)request.payload()).injection(),T);kind=FactIntent.Kind.INJECTION;}
            var d=store.create(key,kind,draft,T);
            var confirmed=store.confirm(d,T);
            var started=store.begin(confirmed,0);
            var response=ipc.exchange(request);
            check(response instanceof FactWire.Committed,"Missing committed receipt: "+response);
            var committed=(FactWire.Committed)response;
            check(committed.receipt().digest().equals(started.digest()),"Digest mismatch");
            check(ipc.exchange(request).equals(committed),"Idempotent repeat");
            var conflict=new FactWire.Submit(request.requestId(),PROFILE,0,T,T.plusNanos(1),request.payload());
            check(ipc.exchange(conflict).equals(new FactWire.Error(FactWire.Code.CONFLICT)),"Request conflict");
            // Deliberately leave SUBMISSION_STARTED durable to exercise reconciliation on restart.
            return committed.receipt().factId();
        }
        if(mode.equals("recover")){
            var recovered=store.recover(key);
            check(recovered!=null&&recovered.phase()==FactIntent.Phase.UNKNOWN_OUTCOME,"Expected recovered pending intent");
            var r=ipc.exchange(new FactWire.Lookup(request.requestId(),PROFILE,0));
            check(r instanceof FactWire.Committed,"Missing lookup");
            var c=(FactWire.Committed)r;
            check(store.resolve(recovered,c.receipt(),0).phase()==FactIntent.Phase.RECORDED,"Receipt resolution");
            check(ipc.exchange(new FactWire.Lookup(request.requestId(),PROFILE,1)).equals(new FactWire.Error(FactWire.Code.UNKNOWN_OUTCOME)),"Old/new epoch");
            return c.receipt().factId();
        }
        throw new IllegalArgumentException("Bad proof mode");
    }
}
