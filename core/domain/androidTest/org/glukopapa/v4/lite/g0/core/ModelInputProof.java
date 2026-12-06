package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
final class ModelInputProof {
    static final String P=TypedFixtureProof.P;
    static final Instant T=TypedFixtureProof.T;
    static void check(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    static ModelInputFixture.Input read(TypedFixtureStore store,ResultStamp.Model model){
        return ModelInputFixture.read(store,model,P,0,T,T.plusSeconds(60),T.plusSeconds(120));
    }
    static String run(Context c){
        c.deleteDatabase(TypedFixtureStore.DB);
        try(var store=new TypedFixtureStore(c)){
            var svc=new FactService(store);
            var empty=read(store,ResultStamp.Model.COB);
            check(empty.available().isEmpty()&&empty.status()==ResultStamp.Status.UNKNOWN&&empty.settingsVersion()==0,"Empty not zero");
            check(empty.reasons().containsAll(List.of(ModelInputFixture.Reason.SETTINGS_ABSENT,ModelInputFixture.Reason.SETTINGS_NOT_PROVEN)),"Missing settings distinguished");
            var m=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,P),TypedFixtureProof.meal(P));
            var i=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M03,P),TypedFixtureProof.injection(P,m.receipt().factId()));
            var basal=new FactService.Submit("synthetic-basal",P,0,T,T,new FactService.InjectionInput(
                new FactCodec.Injection("synthetic-basal-med",FactCodec.InsulinClass.BASAL,BigDecimal.ONE,null)));
            check(svc.submit(TypedFixtureProof.caller(Module.M03,P),basal) instanceof FactService.Committed,"Basal fixture");
            var other=new FactService.Submit("synthetic-other",P,0,T.plusSeconds(60),T.plusSeconds(60),TypedFixtureProof.meal(P).payload());
            check(svc.submit(TypedFixtureProof.caller(Module.M02,P),other) instanceof FactService.Committed,"Boundary fixture");
            var settings=new SettingsFixtureStore(store);
            check(settings.commit(P,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),T,T,SettingsFixtureStore.Fault.NONE).status()==SettingsFixtureStore.Status.COMMITTED,"Settings fixture");
            var cob=read(store,ResultStamp.Model.COB);var iob=read(store,ResultStamp.Model.IOB);
            check(cob.revision()==5&&iob.revision()==5&&cob.settingsVersion()==1&&iob.settingsVersion()==1,"Same stamp");
            check(cob.reasons().contains(ModelInputFixture.Reason.SETTINGS_NOT_PROVEN)&&!cob.reasons().contains(ModelInputFixture.Reason.SETTINGS_ABSENT),"Stored settings not proof");
            check(cob.available().size()==1&&cob.available().get(0).factId().equals(m.receipt().factId()),"Meal and half-open window");
            check(iob.available().size()==1&&iob.available().get(0).factId().equals(i.receipt().factId()),"Rapid only");
            check(cob.status()==ResultStamp.Status.UNKNOWN&&iob.status()==ResultStamp.Status.UNKNOWN,"No numeric output");
            var corrected=new FactCodec.Meal(List.of(new FactCodec.MealLine("synthetic-row","synthetic-product","synthetic-source","synthetic-v1",
                FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null))),null);
            var request=new Request(new Key(P,Actor.M01,"synthetic-model-edit",0),m.receipt().factId(),Actor.M02,Kind.MEAL,1,State.CONFIRMED,T.plusSeconds(1),T,new Meal(corrected));
            var corrections=new CorrectionFixtureStore(store);
            check(corrections.correct(Actor.M01,P,request,CorrectionFixtureStore.Fault.NONE) instanceof CorrectionFixtureStore.Committed,"Correction");
            var next=read(store,ResultStamp.Model.COB);
            check(next.revision()==6&&next.available().get(0).version()==2&&!next.available().get(0).payloadDigest().equals(cob.available().get(0).payloadDigest()),"Latest head digest");
            check(next.reasons().contains(ModelInputFixture.Reason.UNKNOWN_NUTRIENT),"Missing nutrient");
            var voided=new Request(new Key(P,Actor.M01,"synthetic-model-void",0),m.receipt().factId(),Actor.M02,Kind.MEAL,2,State.VOIDED,T.plusSeconds(2),null,null);
            check(corrections.correct(Actor.M01,P,voided,CorrectionFixtureStore.Fault.NONE) instanceof CorrectionFixtureStore.Committed,"Void");
            check(read(store,ResultStamp.Model.COB).available().isEmpty()&&read(store,ResultStamp.Model.IOB).available().size()==1,"Void excluded, injection retained");
            check(read(store,ResultStamp.Model.COB).revision()==7,"Revision after void");
            var future=ModelInputFixture.read(store,ResultStamp.Model.IOB,P,0,T.minusSeconds(1),T.plusSeconds(1),T.plusSeconds(1));
            check(future.status()==ResultStamp.Status.UNKNOWN&&future.available().isEmpty()&&future.reasons().contains(ModelInputFixture.Reason.FUTURE_CONFIRMED_HEAD),"Future head invalidates mixed snapshot");
            check(settings.commit(P,0,1,new SettingsFixtureStore.Values("Europe/London",null,null,null),T.plusSeconds(200),T.plusSeconds(200),SettingsFixtureStore.Fault.NONE).status()==SettingsFixtureStore.Status.COMMITTED,"Future settings fixture");
            var futureSettings=read(store,ResultStamp.Model.IOB);
            check(futureSettings.available().isEmpty()&&futureSettings.reasons().contains(ModelInputFixture.Reason.FUTURE_CONFIRMED_HEAD),"Future settings invalidates inventory");
            check(ModelInputFixture.read(store,ResultStamp.Model.COB,"synthetic-p2",0,T,T.plusSeconds(60),T.plusSeconds(120)).available().isEmpty(),"Profile isolation");
            try{ModelInputFixture.read(store,ResultStamp.Model.CALC,P,0,T,T.plusSeconds(60),T.plusSeconds(120));throw new AssertionError("Unexpected CALC access");}catch(IllegalArgumentException expected){}
            return "atomic snapshot; half-open interval; rapid only; correction; void; unknown; profile isolation";
        }finally{c.deleteDatabase(TypedFixtureStore.DB);}
    }
}
