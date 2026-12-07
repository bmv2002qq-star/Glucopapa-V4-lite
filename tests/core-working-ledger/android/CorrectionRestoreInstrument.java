package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public final class CorrectionRestoreInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String problem){if(!ok)throw new AssertionError(problem);}
    interface Try {void run()throws Exception;}
    private static void reject(Try operation,String condition)throws Exception{
        try{operation.run();throw new AssertionError("Accepted "+condition);}
        catch(IOException expected){check(expected.getMessage().contains(condition),expected.getMessage());}
    }
    private static String value(SQLiteDatabase db,String query,String... vals){
        try(var q=db.rawQuery(query,vals)){check(q.moveToFirst(),"Missing value");return q.getString(0);}
    }

    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        var pass="Protected archive V2 exact restore fixture".toCharArray();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Isolated probe only");
            String profile="restore2";
            var local=new AtomicReference<>(profile);
            Instant tm=Instant.parse("2026-01-02T12:00:00Z");
            CoreFactLedger.Receipt meal,shot;
            var firstLine=new FactCodec.MealLine("r","sample","fixture","1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var revisedLine=new FactCodec.MealLine("r","sample","fixture","1",FactCodec.Unit.G,new BigDecimal("2"),
                new FactCodec.Nutrients(null,null,null,null));
            try(var v1=new CoreFactLedger(c)){
                check(v1.initializeProfile(profile),"Fresh V1");
                var writer=new ConfirmedFactWriter(v1);
                meal=writer.confirmMeal(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02),
                    "meal-orig",tm,tm,new FactCodec.Meal(List.of(firstLine),null));
                shot=writer.confirmInjection(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M03),
                    "shot-orig",tm,tm,new FactCodec.Injection("sample",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
            }
            var firstRequest=new CorrectionCodec.Request(new CorrectionCodec.Key(profile,CorrectionCodec.Actor.M01,"correction-one",0),
                meal.factId(),CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.CONFIRMED,tm,tm,
                new CorrectionCodec.Meal(new FactCodec.Meal(List.of(revisedLine),null)));
            var secondRequest=new CorrectionCodec.Request(new CorrectionCodec.Key(profile,CorrectionCodec.Actor.M01,"correction-two",0),
                shot.factId(),CorrectionCodec.Actor.M03,FactIntent.Kind.INJECTION,1,CorrectionCodec.State.VOIDED,tm,null,null);
            String stored;
            try(var upgraded=new CorrectionMigrationInstrument.Upgrade(c,false)){
                var preview=new WorkingCorrectionPreview(upgraded::getWritableDatabase,local::get,()->40);
                var writer=new WorkingCorrectionWriter(upgraded::getWritableDatabase,preview);
                var live=upgraded.getWritableDatabase();
                check(writer.confirmed(preview.prepare(firstRequest).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Initial correction");
                var codec=new WorkingCorrectionArchive(c);
                var clean=codec.create(live,profile,pass);
                var restore=new WorkingCorrectionRestore(c,live,local::get,()->50);
                var closed=restore.prepare(clean,profile,pass);closed.close();
                reject(()->restore.confirmed(closed,pass),"Closed");
                var stale=restore.prepare(clean,profile,pass);
                check(writer.confirmed(preview.prepare(secondRequest).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Live correction advances");
                reject(()->restore.confirmed(stale,pass),"Stale");
                var ready=restore.prepare(clean,profile,pass);
                var result=restore.confirmed(ready,pass);
                stored=result.protectedOriginal();
                check(result.epoch()==1 && result.facts()==2 && result.corrections()==1,"Applied V2 and advanced epoch");
                reject(()->restore.confirmed(ready,pass),"Closed");
                check(writer.lookup(firstRequest).code()==WorkingCorrectionWriter.Code.DENIED,"Old receipt epoch denied");
            }
            try(var reopened=new CorrectionMigrationInstrument.Upgrade(c,false)){
                var db=reopened.getWritableDatabase();
                check(meal.factId().equals(value(db,"SELECT meal_fact_id FROM core_fact WHERE fact_id=?",shot.factId())),"Base link retained");
                check(meal.digest().equals(value(db,"SELECT request_digest FROM core_fact WHERE fact_id=?",meal.factId())),"Base receipt retained");
                check(CorrectionCodec.digest(firstRequest).equals(value(db,"SELECT digest FROM core_correction_receipt WHERE request_id=?","correction-one")),"Exact correction receipt");
                check("1".equals(value(db,"SELECT count(*) FROM core_correction_receipt")),"Later receipt not imported");
                var backup=new WorkingCorrectionArchive(c);
                var live=backup.review(db,backup.create(db,profile,pass),profile,pass);
                check(live.epoch()==1 && live.facts()==2 && live.corrections()==1,"Restored archive passes V2 validation");
                var originalPath=c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2").resolve(stored);
                var original=backup.review(db,Files.readAllBytes(originalPath),profile,pass);
                check(original.epoch()==0 && original.facts()==2 && original.corrections()==2,"Protected original remains verifiable");
                try{db.execSQL("DELETE FROM core_correction_receipt");throw new AssertionError("No protection");}
                catch(android.database.sqlite.SQLiteConstraintException preserved){}
            }
            out.putString("result","PASS");out.putString("detail","Confirmed isolated V2 replacement preserves base link and first correction receipt, protects prior V2, changes epoch, denies stale/closed/old lookup");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
        finally{Arrays.fill(pass,'\u0000');}
    }
}
