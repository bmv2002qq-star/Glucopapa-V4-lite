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
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public final class CorrectionArchiveInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    interface CheckedWork {void run()throws Exception;}
    private static void check(boolean got,String msg){if(!got)throw new AssertionError(msg);}
    private static void reject(CheckedWork operation,String problem)throws Exception{
        try{operation.run();throw new AssertionError("Accepted invalid "+problem);}
        catch(IOException correct){check(correct.getMessage().contains(problem),correct.getMessage());}
    }
    private static CorrectionCodec.Request req(String profile,String id,String fact,Instant tm) {
        return new CorrectionCodec.Request(new CorrectionCodec.Key(profile,CorrectionCodec.Actor.M01,id,0),
            fact,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,tm,null,null);
    }
    private byte[] changedReceipt(byte[] packed,char[] key,boolean remove)throws Exception{
        var file=Files.createTempFile(getTargetContext().getCacheDir().toPath(),"isolated-corrupt-",".sqlite");
        byte[] bytes=WorkingBackupEnvelope.unpack(packed,key);
        try{
            Files.write(file,bytes);
            try(var db=SQLiteDatabase.openDatabase(file.toString(),null,SQLiteDatabase.OPEN_READWRITE|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
                String name=remove?"core_correction_receipt_no_delete":"core_correction_receipt_no_update";
                String original;
                try(var q=db.rawQuery("SELECT sql FROM sqlite_master WHERE name=?",new String[]{name})){
                    check(q.moveToFirst(),"Fixture trigger");original=q.getString(0);
                }
                db.execSQL("DROP TRIGGER "+name);
                if(remove)db.execSQL("DELETE FROM core_correction_receipt");
                else db.execSQL("UPDATE core_correction_receipt SET digest=?",new Object[]{"0".repeat(64)});
                db.execSQL(original);
            }
            byte[] changed=Files.readAllBytes(file);
            try{return WorkingBackupEnvelope.pack(changed,key);}
            finally{Arrays.fill(changed,(byte)0);}
        }finally{Arrays.fill(bytes,(byte)0);Files.deleteIfExists(file);}
    }
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        var key="Protected V2 fixture passphrase".toCharArray();
        var other="Incorrect V2 fixture passphrase".toCharArray();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Isolated probe only");
            String profile="archive-fixture";
            var tm=Instant.parse("2026-01-02T12:00:00Z");
            var line=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var meal=new FactCodec.Meal(List.of(line),null);
            String first,second;
            byte[] v1;
            try(var old=new CoreFactLedger(c)){
                check(old.initializeProfile(profile),"Fresh fixture");
                var writer=new ConfirmedFactWriter(old);
                var scope=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02);
                first=writer.confirmMeal(scope,"old1",tm,tm,meal).factId();
                second=writer.confirmMeal(scope,"old2",tm,tm,meal).factId();
                v1=new WorkingLedgerBackup(c,old).create(profile,key);
            }
            try(var v2=new CorrectionMigrationInstrument.Upgrade(c,false)){
                var preview=new WorkingCorrectionPreview(v2::getWritableDatabase,()->profile,()->10);
                var writer=new WorkingCorrectionWriter(v2::getWritableDatabase,preview);
                check(writer.confirmed(preview.prepare(req(profile,"corr1",first,tm)).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"First correction");
                var archive=new WorkingCorrectionArchive(c);
                var db=v2.getWritableDatabase();
                byte[] protectedFirst=archive.create(db,profile,key);
                var prior=archive.review(db,protectedFirst,profile,key);
                check(prior.facts()==2 && prior.corrections()==1 && prior.epoch()==0,"Exact V2 counts");
                check(writer.confirmed(preview.prepare(req(profile,"corr2",second,tm)).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Second correction");
                check(prior.equals(archive.review(db,protectedFirst,profile,key)),"Archive stays at original revision");
                reject(()->archive.review(db,protectedFirst,profile,other),"not authenticated");
                reject(()->archive.review(db,protectedFirst,"wrong",key),"Unowned archive");
                reject(()->archive.review(db,v1,profile,key),"Unexpected V2 schema");
                reject(()->archive.review(db,changedReceipt(protectedFirst,key,false),profile,key),"Correction receipt mismatch");
                reject(()->archive.review(db,changedReceipt(protectedFirst,key,true),profile,key),"Incomplete or unsupported correction");
                check(archive.review(db,archive.create(db,profile,key),profile,key).corrections()==2,
                    "Current history untouched by preview");
                try(var dir=Files.list(WorkingBackupStage.ensure(c.getCacheDir().toPath()))){
                    check(dir.findAny().isEmpty(),"No discarded plain stage");
                }
            }
            out.putString("result","PASS");out.putString("detail","Encrypted V2 snapshot preserved base facts and corrections; v1 mix-up, wrong key/profile and missing or altered receipt refused, no live changes");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
        finally{Arrays.fill(key,'\u0000');Arrays.fill(other,'\u0000');}
    }
}
