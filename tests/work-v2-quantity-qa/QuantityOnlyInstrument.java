package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public final class QuantityOnlyInstrument extends Instrumentation {
    private static final String P="synthetic-owner";
    private static final Instant WHEN=Instant.parse("2026-01-02T12:00:00Z"), CONFIRMED=WHEN.plusSeconds(180);
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void require(boolean pass,String detail){if(!pass)throw new AssertionError(detail);}

    private static CorrectionCodec.Request request(String token,String id,Instant when,FactCodec.Injection item){
        var key=new CorrectionCodec.Key(P,CorrectionCodec.Actor.M01,token,0);
        return new CorrectionCodec.Request(key,id,CorrectionCodec.Actor.M03,FactIntent.Kind.INJECTION,1,
            CorrectionCodec.State.CONFIRMED,CONFIRMED,when,new CorrectionCodec.Injection(item));
    }

    private static long count(SQLiteDatabase db,String table){
        try(var c=db.rawQuery("SELECT COUNT(*) FROM "+table,null)){
            if(!c.moveToFirst())throw new AssertionError("count");return c.getLong(0);
        }
    }

    @Override public void onStart(){
        var reply=new Bundle();
        try{
            var app=getTargetContext();
            require(app.getPackageName().equals("org.glukopapa.v4.lite.qa.v2quantity"),"isolated package");
            FactCodec.Injection original;
            String shotId, other;
            try(var ledger=new CoreFactLedger(app)){
                ledger.initializeProfile(P);
                var w=new ConfirmedFactWriter(ledger);
                var meal=new FactCodec.Meal(List.of(new FactCodec.MealLine("row","fixture","manual","v1",
                    FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null))),null);
                var ms=new ConfirmedFactWriter.VerifiedScope(P,0,ConfirmedFactWriter.Role.M02);
                var is=new ConfirmedFactWriter.VerifiedScope(P,0,ConfirmedFactWriter.Role.M03);
                String link=w.confirmMeal(ms,"first-meal",WHEN,WHEN,meal).factId();
                other=w.confirmMeal(ms,"other-meal",WHEN,WHEN,meal).factId();
                original=new FactCodec.Injection("fixture-only",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,link);
                shotId=w.confirmInjection(is,"base-shot",WHEN,WHEN,original).factId();
            }
            try(var store=new WorkingV2DetailActivity.Journal(app)){
                var db=store.getWritableDatabase();
                require(db.getVersion()==2 && count(db,"core_fact")==3,"V2 preserves three synthetic originals");
                var preview=new WorkingCorrectionPreview(store::getWritableDatabase,()->P,android.os.SystemClock::elapsedRealtime);
                var writer=new WorkingCorrectionWriter(store::getWritableDatabase,preview);
                BigDecimal two=new BigDecimal("2");
                var allowed=new FactCodec.Injection(original.medicationId(),original.insulinClass(),two,original.mealFactId());
                var negatives=List.of(
                    request("wrong-med",shotId,WHEN,new FactCodec.Injection("fixture-other",original.insulinClass(),two,original.mealFactId())),
                    request("wrong-class",shotId,WHEN,new FactCodec.Injection(original.medicationId(),FactCodec.InsulinClass.BASAL,two,original.mealFactId())),
                    request("wrong-time",shotId,WHEN.plusSeconds(1),allowed),
                    request("wrong-link",shotId,WHEN,new FactCodec.Injection(original.medicationId(),original.insulinClass(),two,other)),
                    request("drop-link",shotId,WHEN,new FactCodec.Injection(original.medicationId(),original.insulinClass(),two,null)),
                    request("same-value",shotId,WHEN,new FactCodec.Injection(original.medicationId(),original.insulinClass(),new BigDecimal("1.00"),original.mealFactId()))
                );
                for(var test:negatives){
                    var denied=preview.prepare(test);
                    require(denied.status()==WorkingCorrectionPreview.Status.TARGET_UNAVAILABLE && denied.ticket()==null,
                        test.key().requestId());
                }
                require(count(db,"core_fact")==3 && count(db,"core_correction_event")==0
                    && count(db,"core_correction_receipt")==0,"denials are read-only");
                var wanted=request("quantity-only",shotId,WHEN,allowed);
                var prepared=preview.prepare(wanted);
                require(prepared.ticket()!=null,"exact quantity-only preview");
                var saved=writer.confirmed(prepared.ticket());
                require(saved.code()==WorkingCorrectionWriter.Code.SAVED && saved.receipt()!=null
                    && writer.lookup(wanted).code()==WorkingCorrectionWriter.Code.EXISTING,"actual writer receipt");
                require(writer.confirmed(prepared.ticket()).code()==WorkingCorrectionWriter.Code.DENIED,"one shot");
                require(count(db,"core_fact")==3 && count(db,"core_correction_event")==1
                    && count(db,"core_correction_receipt")==1,"one correction and receipt only");
                var projection=new WorkingCorrectionProjection(db,()->P);
                var result=projection.read(projection.open(P),shotId);
                require(result.status()==WorkingCorrectionProjection.Status.AMENDED
                    && result.original().when().equals(WHEN) && result.effective().when().equals(WHEN),"time kept");
                require(Arrays.equals(WorkingFactPayload.encode(result.original().payload()),
                    WorkingFactPayload.encode(new WorkingFactPayload.InjectionFact(original))),"original exact payload");
                require(Arrays.equals(WorkingFactPayload.encode(result.effective().payload()),
                    WorkingFactPayload.encode(new WorkingFactPayload.InjectionFact(allowed))),"exact changed amount only");
            }
            reply.putString("result","PASS");
            reply.putString("detail","six independent synthetic denials; actual V2 writer saved only quantity, original payload and time stayed exact");
            finish(Activity.RESULT_OK,reply);
        }catch(Exception|AssertionError ex){
            reply.putString("result","FAIL");reply.putString("detail",android.util.Log.getStackTraceString(ex));
            finish(Activity.RESULT_CANCELED,reply);
        }
    }
}
