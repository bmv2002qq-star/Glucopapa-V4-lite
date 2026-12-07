package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import static org.glukopapa.v4.lite.working.WorkingCorrectionProjection.Status.*;

public final class CorrectionProjectionInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
    private static FactCodec.Meal meal(String portion){
        return new FactCodec.Meal(List.of(new FactCodec.MealLine("r","fixture","manual","1",FactCodec.Unit.G,
            new BigDecimal(portion),new FactCodec.Nutrients(null,null,null,null))),null);
    }
    private static BigDecimal portion(WorkingCorrectionProjection.Entry e){
        return ((WorkingFactPayload.MealFact)e.payload()).meal().items().get(0).portion();
    }
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Isolated probe only");
            String profile="projection-fixture";
            var owner=new AtomicReference<>(profile);
            Instant t=Instant.parse("2026-01-02T12:00:00Z");
            String one,two;
            try(var old=new CoreFactLedger(c)){
                check(old.initializeProfile(profile),"Fresh fixture");
                var w=new ConfirmedFactWriter(old);var k=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02);
                one=w.confirmMeal(k,"first",t,t,meal("1")).factId();
                two=w.confirmMeal(k,"second",t,t,meal("2")).factId();
            }
            try(var upgraded=new CorrectionMigrationInstrument.Upgrade(c,false)){
                var d=upgraded.getWritableDatabase();
                var view=new WorkingCorrectionProjection(d,owner::get);
                var start=view.open(profile);
                check(view.read(start,one).status()==ORIGINAL && portion(view.read(start,one).effective()).compareTo(BigDecimal.ONE)==0,
                    "Original literal");
                var preview=new WorkingCorrectionPreview(upgraded::getWritableDatabase,owner::get,()->15);
                var write=new WorkingCorrectionWriter(upgraded::getWritableDatabase,preview);
                var fix=new CorrectionCodec.Request(new CorrectionCodec.Key(profile,CorrectionCodec.Actor.M01,"fix-one",0),
                    one,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.CONFIRMED,t,t,new CorrectionCodec.Meal(meal("3")));
                check(write.confirmed(preview.prepare(fix).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"First correction");
                check(view.read(start,one).status()==STALE,"Old correction snapshot");
                var now=view.open(profile);var amended=view.read(now,one);
                check(amended.status()==AMENDED && amended.version()==2
                    && portion(amended.original()).compareTo(BigDecimal.ONE)==0
                    && portion(amended.effective()).compareTo(new BigDecimal("3"))==0,"Original and correction both readable");
                var cancel=new CorrectionCodec.Request(new CorrectionCodec.Key(profile,CorrectionCodec.Actor.M01,"void-two",0),
                    two,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,t,null,null);
                check(write.confirmed(preview.prepare(cancel).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Independent void");
                check(view.read(now,two).status()==STALE,"Old count not reusable");
                var latest=view.open(profile);var removed=view.read(latest,two);
                check(removed.status()==VOIDED && removed.effective()==null
                    && portion(removed.original()).compareTo(new BigDecimal("2"))==0,"Void is not erased original");
                owner.set("other");check(view.read(latest,two).status()==DENIED && view.open(profile)==null,"No details after scope changes");
                owner.set(profile);
                d.execSQL("DROP TRIGGER core_correction_receipt_no_delete");
                d.execSQL("DELETE FROM core_correction_receipt WHERE fact_id=?",new Object[]{one});
                check(view.read(view.open(profile),one).status()==DAMAGED,"Missing receipt must not look amended");
            }
            out.putString("result","PASS");out.putString("detail","Original, amended and voided projections preserve literal base; old snapshot/revoked profile and missing receipt denied");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
    }
}
