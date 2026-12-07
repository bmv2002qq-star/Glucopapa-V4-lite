package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public final class CorrectionLegacyArchiveInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    interface Try {void run()throws Exception;}
    private static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
    private static void reject(Try f,String why)throws Exception{
        try{f.run();throw new AssertionError("Accepted "+why);}
        catch(IOException e){check(e.getMessage().contains(why),e.getMessage());}
    }
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        char[] pass="Approved legacy fixture copy phrase".toCharArray();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Disposable package only");
            String profile="legacy-fixture";
            var t=Instant.parse("2026-01-02T12:00:00Z");
            var line=new FactCodec.MealLine("fixture","fixture","fixture","1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var food=new FactCodec.Meal(List.of(line),null);
            CoreFactLedger.Receipt meal,shot;byte[] encryptedV1;
            try(var source=new CoreFactLedger(c)){
                check(source.initializeProfile(profile),"Fresh profile");
                var w=new ConfirmedFactWriter(source);
                meal=w.confirmMeal(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02),"initial1",t,t,food);
                shot=w.confirmInjection(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M03),
                    "initial2",t,t,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
                encryptedV1=new WorkingLedgerBackup(c,source).create(profile,pass);
            }
            var unchanged=encryptedV1.clone();
            try(var current=new CorrectionMigrationInstrument.Upgrade(c,false)){
                var d=current.getWritableDatabase();
                var correction=new CorrectionCodec.Request(new CorrectionCodec.Key(profile,CorrectionCodec.Actor.M01,"corr",0),
                    shot.factId(),CorrectionCodec.Actor.M03,FactIntent.Kind.INJECTION,1,CorrectionCodec.State.VOIDED,t,null,null);
                var review=new WorkingCorrectionPreview(current::getWritableDatabase,()->profile,()->10);
                var writer=new WorkingCorrectionWriter(current::getWritableDatabase,review);
                check(writer.confirmed(review.prepare(correction).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"One V2 correction");
                var archive=new WorkingCorrectionArchive(c);
                reject(()->archive.review(d,encryptedV1,profile,pass),"Unexpected V2 schema");
                reject(()->archive.convertLegacy(d,encryptedV1,"foreign",pass),"Unowned archive");
                reject(()->archive.convertLegacy(d,encryptedV1,profile,"Unrelated legacy phrase".toCharArray()),"not authenticated");
                var v2=archive.convertLegacy(d,encryptedV1,profile,pass);
                check(Arrays.equals(unchanged,encryptedV1),"Input untouched");
                var info=archive.review(d,v2,profile,pass);
                check(info.facts()==2 && info.corrections()==0 && info.epoch()==0,"No synthetic correction generated");
                reject(()->archive.convertLegacy(d,v2,profile,pass),"Unexpected V1 schema");
                check(writer.lookup(correction).code()==WorkingCorrectionWriter.Code.EXISTING,"Live history unchanged before explicit restore");
                var restore=new WorkingCorrectionRestore(c,d,()->profile,()->50);
                var applied=restore.confirmed(restore.prepare(v2,profile,pass),pass);
                check(applied.epoch()==1 && applied.corrections()==0 && applied.facts()==2,"Explicit versioned restore");
                try(var q=d.rawQuery("SELECT meal_fact_id,request_digest FROM core_fact WHERE fact_id=?",new String[]{shot.factId()})){
                    check(q.moveToFirst() && meal.factId().equals(q.getString(0)) && shot.digest().equals(q.getString(1)),"Exact legacy link and receipt");
                }
                var original=c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2").resolve(applied.protectedOriginal());
                check(archive.review(d,Files.readAllBytes(original),profile,pass).corrections()==1,"Prior correction protected");
                try(var files=Files.list(WorkingBackupStage.ensure(c.getCacheDir().toPath()))){
                    check(files.findAny().isEmpty(),"Temporary plaintext cleaned");
                }
            }
            out.putString("result","PASS");out.putString("detail","Authenticated legacy snapshot converted privately; original bytes untouched, exact facts and link restored only after confirmation, prior V2 correction protected");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
        finally{Arrays.fill(pass,'\u0000');}
    }
}
