package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class LedgerRestoreInstrument extends Instrumentation {
    interface Work {void run()throws Exception;}
    @Override public void onCreate(Bundle args) {super.onCreate(args);start();}
    private static void check(boolean yes,String phase) {if(!yes)throw new AssertionError(phase);}
    private static void reject(Work fn,String why) throws Exception {
        try {fn.run();} catch(IOException expected){return;} throw new AssertionError(why);
    }
    @Override public void onStart() {
        var context=getTargetContext();var out=new Bundle();
        try {
            check(context.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"isolated only");
            context.deleteDatabase(CoreFactLedger.DB);
            var directory=context.getNoBackupFilesDir().toPath().resolve("pre-restore-ledger");
            if(Files.isDirectory(directory))try(var files=Files.list(directory)) {
                for(var p:files.toList())Files.delete(p);
            }
            char[] pw="Temporary fixture restore phrase".toCharArray();
            var t=Instant.parse("2026-01-02T12:00:00Z");
            try(var ledger=new CoreFactLedger(context)) {
                ledger.initializeProfile("p");
                var writer=new ConfirmedFactWriter(ledger);
                var owner=new ConfirmedFactWriter.VerifiedScope("p",0,ConfirmedFactWriter.Role.M02);
                var injector=new ConfirmedFactWriter.VerifiedScope("p",0,ConfirmedFactWriter.Role.M03);
                var line=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                var food=new FactCodec.Meal(List.of(line),null);
                var meal=writer.confirmMeal(owner,"first",t,t,food);
                var shot=writer.confirmInjection(injector,"linked",t,t,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,
                    BigDecimal.ONE,meal.factId()));
                check(shot.revision()==2,"archive contains linked fact");
                var backup=new WorkingLedgerBackup(context,ledger);
                var file=backup.create("p",pw);
                var restore=new WorkingLedgerRestore(context,ledger);
                var stale=restore.prepare(file,"p",pw);
                writer.confirmMeal(owner,"third",t,t,food);
                reject(()->restore.confirm(stale,pw),"stale authorization");
                check(ledger.head("p").revision()==3,"stale leaves original");
                var abandoned=restore.prepare(file,"p",pw);
                abandoned.close();
                reject(()->restore.confirm(abandoned,pw),"cancel means no write");
                check(ledger.head("p").revision()==3,"cancel leaves original");
                var ready=restore.prepare(file,"p",pw);
                var result=restore.confirm(ready,pw);
                check(result.restoredRevision()==2 && result.newEpoch()==1 && ledger.head("p").epoch()==1,"new epoch");
                check(writer.confirmMeal(owner,"late",t,t,food).status()==CoreFactLedger.Status.STALE_EPOCH,"old writer denied");
                reject(()->restore.confirm(ready,pw),"one-shot native review");
                var back=backup.preview(Files.readAllBytes(directory.resolve(result.protectedOriginalName())),"p",pw);
                check(back.revision()==3 && back.meals()==2 && back.injections()==1,"original is recoverable");
                var returned=backup.preview(backup.create("p",pw),"p",pw);
                check(returned.epoch()==1 && returned.revision()==2 && returned.meals()==1 && returned.injections()==1,"restored typed facts verified");
                var fresh=new ConfirmedFactWriter.VerifiedScope("p",1,ConfirmedFactWriter.Role.M02);
                check(writer.confirmMeal(fresh,"next",t,t,food).revision()==3,"new writer advances restored journal");
                try {
                    ledger.getWritableDatabase().execSQL("DELETE FROM core_fact");
                    throw new AssertionError("immutable trigger not restored");
                } catch(android.database.sqlite.SQLiteConstraintException expected) { /* protected */ }
            } finally {java.util.Arrays.fill(pw,'\u0000');}
            check(context.deleteDatabase(CoreFactLedger.DB),"cleanup");
            try(var files=Files.list(directory)){for(var p:files.toList())Files.delete(p);}
            out.putString("result","PASS");out.putString("detail","stale and cancelled review denied; original encrypted recovery; atomic restore; linked facts; old epoch denied; immutable guards reinstated");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError e) {
            context.deleteDatabase(CoreFactLedger.DB);
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);
        }
    }
}
