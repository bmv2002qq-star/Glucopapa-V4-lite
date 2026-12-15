package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import java.nio.charset.StandardCharsets;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public class CorrectionRestoreInstrument extends Instrumentation {
    protected boolean rollbackProbe(){return false;}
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

    private static List<java.nio.file.Path> originals(java.nio.file.Path directory)throws IOException{
        try(var files=Files.list(directory)){return files.sorted().toList();}
    }
    private static void assertEmptyTarget(SQLiteDatabase db){
        check("0:0".equals(value(db,"SELECT epoch||':'||revision FROM core_profile")),"Guard denial changed head");
        check("0".equals(value(db,"SELECT count(*) FROM core_fact")),"Guard denial wrote facts");
        check("0".equals(value(db,"SELECT count(*) FROM core_correction_event")),"Guard denial wrote corrections");
        check("0".equals(value(db,"SELECT count(*) FROM core_correction_receipt")),"Guard denial wrote receipts");
    }
    private static void checkCompanionContinuity(Context c,SQLiteDatabase db,WorkingCorrectionRestore restore,
                                                  WorkingOwnerState owner,byte[] archive,char[] phrase)throws Exception{
        var recovery=c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2");
        var before=originals(recovery);
        var expectedSource=archive.clone();
        var pairCurrent=new AtomicBoolean(true);
        try{
            reject(()->restore.prepareForFirstOwner(archive,owner,phrase,null),"companion pair required");
            try(var ticket=restore.prepareForFirstOwner(archive,owner,phrase,pairCurrent::get)){
                pairCurrent.set(false); // The exact approved pair became unavailable after preview.
                reject(()->restore.confirmed(ticket,phrase),"companion pair changed");
                reject(()->restore.confirmed(ticket,phrase),"Closed");
            }
            pairCurrent.set(true);
            try(var ticket=restore.prepareForFirstOwner(archive,owner,phrase,()->{
                if(!pairCurrent.get())throw new IllegalStateException("Fixture query failed");
                return true;
            })){
                pairCurrent.set(false);
                reject(()->restore.confirmed(ticket,phrase),"companion pair changed");
            }
            assertEmptyTarget(db);
            check(before.equals(originals(recovery)),"Early denial published a protected original");
            check(Arrays.equals(expectedSource,archive),"Early denial altered the source archive");
            var lateCheck=new AtomicBoolean(false);
            try(var ticket=restore.prepareForFirstOwner(archive,owner,phrase,()->{
                if(!db.inTransaction())return true;
                lateCheck.set(true);
                return false;
            })){
                reject(()->restore.confirmed(ticket,phrase),"companion pair changed");
            }
            check(lateCheck.get(),"Fixture never reached transactional continuity check");
            assertEmptyTarget(db);
            check(Arrays.equals(expectedSource,archive),"Rollback altered the source archive");
            var added=originals(recovery).stream().filter(p->!before.contains(p)).toList();
            check(added.size()==1,"Late rollback should retain exactly one protected original");
            var protectedData=Files.readAllBytes(added.get(0));
            try{
                var checked=new WorkingCorrectionArchive(c).review(db,protectedData,WorkingOwnerState.PROFILE,phrase);
                check(checked.epoch()==0 && checked.facts()==0 && checked.corrections()==0,
                    "Late denial did not retain the pre-restore snapshot");
            }finally{Arrays.fill(protectedData,(byte)0);}
            System.out.println("PASS first-owner restore refuses missing or changed companion guard before protection and rolls back late denial");
        }finally{
            Arrays.fill(expectedSource,(byte)0);
            for(var file:originals(recovery))if(!before.contains(file))Files.deleteIfExists(file);
        }
    }

    private static void checkEmptyOnly(Context c,byte[] archive,String profile,char[] phrase,String originalId,String digest)throws Exception{
        var dir=Files.createTempDirectory(c.getCacheDir().toPath(),"gp4-empty-restore-");
        var dbFile=dir.resolve("empty.sqlite");
        java.nio.file.Path fixtureOriginal=null;
        try(var db=SQLiteDatabase.openOrCreateDatabase(dbFile.toFile(),null)){
            db.setForeignKeyConstraintsEnabled(true);
            try(var v1=c.getAssets().open("v4-working-ledger-v1.sql");
                var v2=c.getAssets().open(WorkingCorrectionMigration.ASSET)){
                var text=new String(v1.readNBytes(16_385),StandardCharsets.UTF_8);
                for(var sql:text.split("(?m)^-- @statement$"))if(!sql.isBlank())db.execSQL(sql.trim());
                db.setVersion(1);
                db.beginTransaction();
                try{
                    WorkingCorrectionMigration.apply(db,v2);db.setVersion(2);db.setTransactionSuccessful();
                }finally{db.endTransaction();}
            }
            db.execSQL("INSERT INTO core_profile(profile_id,epoch,revision) VALUES(?,0,0)",new Object[]{profile});
            var restore=new WorkingCorrectionRestore(c,db,()->profile,()->50);
            var prefs=c.getSharedPreferences("working-owner",Context.MODE_PRIVATE);
            var owner=new WorkingOwnerState(c);
            reject(()->restore.prepareForFirstOwner(archive,owner,phrase,()->true),"Owner has granted module access");
            check(prefs.edit().putBoolean("ownerConfigured",true).commit(),"Fixture owner acknowledgement");
            try(var ticket=restore.prepareForFirstOwner(archive,owner,phrase,()->true)){
                check(owner.toggleRecord(ConfirmedFactWriter.Role.M02),"Issue access after preview");
                reject(()->restore.confirmed(ticket,phrase),"Owner has granted module access");
                check("0".equals(value(db,"SELECT count(*) FROM core_fact")),"Permission change must not import facts");
            }
            check(owner.toggleRecord(ConfirmedFactWriter.Role.M02),"Revoke access without removing its history");
            check(owner.recordGrant(ConfirmedFactWriter.Role.M02)==0,"Access no longer enabled");
            reject(()->restore.prepareForFirstOwner(archive,owner,phrase,()->true),"Owner has granted module access");
            check(prefs.edit().putString("journalGrant","damaged").commit(),"Fixture malformed grant");
            reject(()->restore.prepareForFirstOwner(archive,owner,phrase,()->true),"Owner has granted module access");
            // Fixture-only clean slate between independent cases, not an app operation.
            check(prefs.edit().clear().putBoolean("ownerConfigured",true).commit(),"Reset isolated owner fixture");
            try(var ticket=restore.prepareEmpty(archive,profile,phrase)){
                check(ticket.currentFacts()==0&&ticket.incomingFacts()==2,"Expected a preview into an empty profile");
                db.execSQL("UPDATE core_profile SET epoch=1 WHERE profile_id=?",new Object[]{profile});
                reject(()->restore.confirmed(ticket,phrase),"fresh empty journal");
                check("0".equals(value(db,"SELECT count(*) FROM core_fact")),"Stale empty review must write nothing");
            }
            db.execSQL("UPDATE core_profile SET epoch=0 WHERE profile_id=?",new Object[]{profile});
            checkCompanionContinuity(c,db,restore,owner,archive,phrase);
            try(var ticket=restore.prepareForFirstOwner(archive,owner,phrase,()->true)){
                var result=restore.confirmed(ticket,phrase);
                fixtureOriginal=c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2")
                    .resolve(result.protectedOriginal());
                check(result.epoch()==1&&result.facts()==2&&result.corrections()==1,"Exact empty restore");
            }
            check(digest.equals(value(db,"SELECT request_digest FROM core_fact WHERE fact_id=?",originalId)),"Base receipt changed");
            check(originalId.equals(value(db,"SELECT meal_fact_id FROM core_fact WHERE kind='INJECTION'")),"Meal link changed");
            reject(()->restore.prepareForFirstOwner(archive,owner,phrase,()->true),"fresh empty journal");
            System.out.println("PASS first-owner restore rejects changed, revoked or malformed module grants and imports nothing");
            System.out.println("PASS empty-only V2 recovery validates a fresh profile twice, keeps the exact receipt and meal link, and cannot run twice");
        }finally{
            if(fixtureOriginal!=null)Files.deleteIfExists(fixtureOriginal);
            WorkingCorrectionExport.clear(dbFile);Files.deleteIfExists(dir);
        }
    }

    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        var pass="Protected archive V2 exact restore fixture".toCharArray();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Isolated probe only");
            String profile=WorkingOwnerState.PROFILE;
            var local=new AtomicReference<>(profile);
            Instant tm=Instant.parse("2026-01-02T12:00:00Z");
            CoreFactLedger.Receipt meal,shot;
            var firstLine=new FactCodec.MealLine("r","sample","manual","1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var revisedLine=new FactCodec.MealLine("r","sample","manual","1",FactCodec.Unit.G,new BigDecimal("2"),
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
                if(!rollbackProbe()){
                    reject(()->restore.prepareEmpty(clean,profile,pass),"fresh empty journal");
                    checkEmptyOnly(c,clean,profile,pass,meal.factId(),meal.digest());
                    out.putString("empty_only","PASS fresh profile only; blocked populated or changed target and preserved receipt/link");
                }
                var closed=restore.prepare(clean,profile,pass);closed.close();
                reject(()->restore.confirmed(closed,pass),"Closed");
                var stale=restore.prepare(clean,profile,pass);
                check(writer.confirmed(preview.prepare(secondRequest).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Live correction advances");
                reject(()->restore.confirmed(stale,pass),"Stale");
                if(!rollbackProbe()){
                    // Confirmation was timely, but validation consumed the remaining review window.
                    var ticks=new java.util.concurrent.atomic.AtomicInteger();
                    var late=new WorkingCorrectionRestore(c,live,local::get,
                        ()->ticks.getAndIncrement()<2?50:120_050);
                    var expiring=late.prepare(clean,profile,pass);
                    reject(()->late.confirmed(expiring,pass),"expired review");
                    check("0".equals(value(live,"SELECT epoch FROM core_profile")) &&
                          "2".equals(value(live,"SELECT count(*) FROM core_correction_receipt")),
                          "Expired confirmation must not touch current state");
                    try(var files=Files.list(c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2"))){
                        check(files.findAny().isEmpty(),"Expired before protection must not publish an original");
                    }
                }
                var ready=restore.prepare(clean,profile,pass);
                if(rollbackProbe()){
                    // Fixture only: exact marker fires after old rows are gone and one archived correction is back.
                    var marker="fixture_v2_receipt_after_replace";
                    live.execSQL("CREATE TEMP TRIGGER gp4_restore_receipt_fault BEFORE INSERT ON main.core_correction_receipt "
                        +"WHEN (SELECT count(*) FROM main.core_fact)=2 "
                        +"AND (SELECT count(*) FROM main.core_correction_event)=1 "
                        +"AND NOT EXISTS(SELECT 1 FROM main.core_correction_receipt) "
                        +"BEGIN SELECT RAISE(ABORT,'"+marker+"'); END");
                    try {
                        restore.confirmed(ready,pass);
                        throw new AssertionError("The receipt insert did not fail");
                    } catch(IOException expected){
                        check(expected.getCause()!=null && expected.getCause().getMessage().contains(marker),"Exact late SQLite failure");
                    } finally {live.execSQL("DROP TRIGGER IF EXISTS temp.gp4_restore_receipt_fault");}
                    reject(()->restore.confirmed(ready,pass),"Closed");
                    var directory=c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2");
                    try(var files=Files.list(directory)){
                        var candidates=files.toList();
                        check(candidates.size()==1,"Protected original exists");
                        stored=candidates.get(0).getFileName().toString();
                    }
                } else {
                    var result=restore.confirmed(ready,pass);
                    stored=result.protectedOriginal();
                    check(result.epoch()==1 && result.facts()==2 && result.corrections()==1,"Applied V2 and advanced epoch");
                    reject(()->restore.confirmed(ready,pass),"Closed");
                    check(writer.lookup(firstRequest).code()==WorkingCorrectionWriter.Code.DENIED,"Old receipt epoch denied");
                }
            }
            try(var reopened=new CorrectionMigrationInstrument.Upgrade(c,false)){
                var db=reopened.getWritableDatabase();
                check(meal.factId().equals(value(db,"SELECT meal_fact_id FROM core_fact WHERE fact_id=?",shot.factId())),"Base link retained");
                check(meal.digest().equals(value(db,"SELECT request_digest FROM core_fact WHERE fact_id=?",meal.factId())),"Base receipt retained");
                check(CorrectionCodec.digest(firstRequest).equals(value(db,"SELECT digest FROM core_correction_receipt WHERE request_id=?","correction-one")),"Exact correction receipt");
                check((rollbackProbe()?"2":"1").equals(value(db,"SELECT count(*) FROM core_correction_receipt")),"Expected receipt count");
                if(rollbackProbe())check(CorrectionCodec.digest(secondRequest).equals(
                    value(db,"SELECT digest FROM core_correction_receipt WHERE request_id=?","correction-two")),"Later receipt survives rollback");
                var backup=new WorkingCorrectionArchive(c);
                var live=backup.review(db,backup.create(db,profile,pass),profile,pass);
                check(live.epoch()==(rollbackProbe()?0:1) && live.facts()==2 && live.corrections()==(rollbackProbe()?2:1),
                    "Open database matches expected epoch and exact archive validation");
                var originalPath=c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2").resolve(stored);
                var original=backup.review(db,Files.readAllBytes(originalPath),profile,pass);
                check(original.epoch()==0 && original.facts()==2 && original.corrections()==2,"Protected original remains verifiable");
                try{db.execSQL("DELETE FROM core_correction_receipt");throw new AssertionError("No protection");}
                catch(android.database.sqlite.SQLiteConstraintException preserved){}
            }
            if(!rollbackProbe()){
                CoreFactLedger.registerFreshFunctionalV2((ctx, db)->{
                    throw new AssertionError("Expected restored V2 schema without migration");
                });
                try(var ledger=new CoreFactLedger(c)){
                    var before=ledger.head(profile);
                    check(before.epoch()==1,"The restored profile advanced exactly once");
                    check(ledger.lookup(new CoreFactLedger.Scope(profile,"M02",0,"meal-orig")).status()
                        ==CoreFactLedger.Status.STALE_EPOCH,"The historical request is not authorized after restore");
                    check(ledger.lookup(new CoreFactLedger.Scope(profile,"M02",before.epoch(),"meal-orig")).status()
                        ==CoreFactLedger.Status.NOT_FOUND,"Historical receipts were not reissued in the new epoch");
                    check(ledger.head(profile).equals(before),"Receipt lookups do not write");
                    var writer=new ConfirmedFactWriter(ledger);
                    var current=new ConfirmedFactWriter.VerifiedScope(profile,before.epoch(),ConfirmedFactWriter.Role.M02);
                    var mealValue=new FactCodec.Meal(List.of(firstLine),null);
                    var fresh=writer.confirmMeal(current,"restore-fresh-request",tm,tm,mealValue);
                    var replay=writer.confirmMeal(current,"restore-fresh-request",tm,tm,mealValue);
                    check(fresh.status()==CoreFactLedger.Status.COMMITTED && !fresh.factId().equals(meal.factId())
                        && fresh.equals(replay),"One new fact; exact replay returns the same receipt");
                    check(ledger.head(profile).revision()==before.revision()+1
                        && "3".equals(value(ledger.getReadableDatabase(),"SELECT count(*) FROM core_fact")),
                        "Replay must not add a fact or advance the journal");
                    check(meal.digest().equals(value(ledger.getReadableDatabase(),
                        "SELECT request_digest FROM core_fact WHERE fact_id=?",meal.factId()))
                        && meal.factId().equals(value(ledger.getReadableDatabase(),
                        "SELECT meal_fact_id FROM core_fact WHERE fact_id=?",shot.factId())),
                        "The original digest and linked food record are preserved");
                }
                out.putString("restore_request_continuity","PASS");
            }
            out.putString("result","PASS");out.putString("detail",rollbackProbe()
                ?"Exact late V2 receipt failure rolled back base, correction history and epoch; both receipts and encrypted original remained valid"
                :"Confirmed isolated V2 replacement preserves base link and first correction receipt, protects prior V2, changes epoch, denies expired-after-validation, stale, closed and old lookup");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
        finally{Arrays.fill(pass,'\u0000');}
    }
}
