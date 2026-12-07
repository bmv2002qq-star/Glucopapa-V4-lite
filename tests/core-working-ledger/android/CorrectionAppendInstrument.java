package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import static org.glukopapa.v4.lite.working.WorkingCorrectionWriter.Code.*;

public final class CorrectionAppendInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
    private static long count(SQLiteDatabase d,String table){
        try(var q=d.rawQuery("SELECT COUNT(*) FROM "+table,null)){
            check(q.moveToFirst(),"Missing count");return q.getLong(0);
        }
    }
    private static CorrectionCodec.Request request(String id,String fact,Instant tm,FactCodec.Meal replacement){
        return new CorrectionCodec.Request(new CorrectionCodec.Key("local-fixture",CorrectionCodec.Actor.M01,id,0),
            fact,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,
            replacement==null?CorrectionCodec.State.VOIDED:CorrectionCodec.State.CONFIRMED,tm,
            replacement==null?null:tm,replacement==null?null:new CorrectionCodec.Meal(replacement));
    }
    @Override public void onStart(){
        var app=getTargetContext();var out=new Bundle();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(app.getPackageName()),"Isolated probe only");
            var profile="local-fixture";
            var tm=Instant.parse("2026-01-02T12:00:00Z");
            var line=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var updated=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,new BigDecimal("2"),
                new FactCodec.Nutrients(null,null,null,null));
            var meal=new FactCodec.Meal(List.of(line),null);
            var owner=new AtomicReference<>(profile);
            String first,second,linked;
            CoreFactLedger.Receipt original;
            try(var base=new CoreFactLedger(app)){
                check(base.initializeProfile(profile),"Seed once");
                var writer=new ConfirmedFactWriter(base);
                var scope=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02);
                original=writer.confirmMeal(scope,"create1",tm,tm,meal);
                first=original.factId();second=writer.confirmMeal(scope,"create2",tm,tm,meal).factId();
                linked=writer.confirmMeal(scope,"create3",tm,tm,meal).factId();
                var i=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M03);
                check(writer.confirmInjection(i,"create4",tm,tm,new FactCodec.Injection("fixture",
                    FactCodec.InsulinClass.RAPID,BigDecimal.ONE,linked)).revision()==4,"Existing linked history");
            }
            var replacement=request("corr1",first,tm,new FactCodec.Meal(List.of(updated),null));
            var secondRequest=request("corr2",second,tm,null);
            try(var candidate=new CorrectionMigrationInstrument.Upgrade(app,false)){
                var preview=new WorkingCorrectionPreview(candidate::getWritableDatabase,owner::get,()->50);
                var writer=new WorkingCorrectionWriter(candidate::getWritableDatabase,preview);
                var db=candidate.getWritableDatabase();
                var linkRequest=request("corr3",linked,tm,null);
                check(writer.confirmed(preview.prepare(linkRequest).ticket()).code()==CONFLICT,"Linked meal protected");
                db.execSQL("CREATE TEMP TRIGGER gp4_fail_receipt BEFORE INSERT ON main.core_correction_receipt "
                    +"WHEN EXISTS (SELECT 1 FROM main.core_correction_event) BEGIN SELECT RAISE(ABORT,'fixture receipt fail'); END");
                try{
                    var doomed=preview.prepare(replacement).ticket();
                    check(writer.confirmed(doomed).code()==RECEIPT_UNAVAILABLE,"Receipt failed after inserting the event");
                    check(count(db,"core_correction_event")==0 && count(db,"core_correction_receipt")==0,"Atomic rollback");
                }finally{db.execSQL("DROP TRIGGER IF EXISTS temp.gp4_fail_receipt");}
                var oldSecond=preview.prepare(secondRequest).ticket();
                var firstTicket=preview.prepare(replacement).ticket();
                var committed=writer.confirmed(firstTicket);
                check(committed.code()==SAVED && CorrectionCodec.matches(replacement,committed.receipt(),0),"Correction and receipt");
                check(writer.confirmed(firstTicket).code()==DENIED,"Ticket cannot repeat");
                check(writer.confirmed(oldSecond).code()==DENIED,"Changed correction sequence fences older preview");
                check(writer.confirmed(preview.prepare(secondRequest).ticket()).code()==SAVED,"Separate void event");
                check(count(db,"core_fact")==4 && count(db,"core_correction_event")==2 && count(db,"core_correction_receipt")==2,"No baseline rewrite");
                try(var q=db.rawQuery("SELECT request_digest,payload FROM core_fact WHERE fact_id=?",new String[]{first})){
                    check(q.moveToFirst() && original.digest().equals(q.getString(0))
                       && WorkingFactPayload.decode(q.getBlob(1)) instanceof WorkingFactPayload.MealFact baseMeal
                       && baseMeal.meal().items().get(0).portion().equals(BigDecimal.ONE),"Original bytes still readable");
                }
            }
            try(var reopened=new CorrectionMigrationInstrument.Upgrade(app,false)){
                var review=new WorkingCorrectionPreview(reopened::getWritableDatabase,owner::get,()->60);
                var writer=new WorkingCorrectionWriter(reopened::getWritableDatabase,review);
                check(writer.lookup(replacement).code()==EXISTING && writer.lookup(secondRequest).code()==EXISTING,"Durable same receipts");
                var conflicting=request("corr1",first,tm,null);
                check(writer.lookup(conflicting).code()==CONFLICT,"Same request must not accept different details");
                owner.set("other");check(writer.lookup(replacement).code()==DENIED,"Lookup still needs owner");
            }
            out.putString("result","PASS");out.putString("detail","Receipt failure rolled back event; one-shot, stale correction sequence, linked-meal protection, exact original and durable scoped receipts");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
    }
}
