package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class LedgerBackupInstrument extends Instrumentation {
    interface Fn { void run() throws Exception; }
    @Override public void onCreate(Bundle args) { super.onCreate(args);start(); }
    private static void check(boolean yes,String phase) { if(!yes) throw new AssertionError(phase); }
    private static void reject(Fn f,String phase) throws Exception {
        try { f.run(); } catch(IOException expected) {return;}
        throw new AssertionError(phase);
    }
    @Override public void onStart() {
        var c=getTargetContext();var out=new Bundle();
        try {
            check(c.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"isolated only");
            c.deleteDatabase(CoreFactLedger.DB);
            char[] pw="Fixture password - not a real user secret".toCharArray();
            var time=Instant.parse("2026-01-01T12:00:00Z");
            try(var store=new CoreFactLedger(c)) {
                var backup=new WorkingLedgerBackup(c,store);
                reject(()->backup.create("a",pw),"missing profile");
                store.initializeProfile("a");
                var row=new FactCodec.MealLine("item","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                var owner=new ConfirmedFactWriter.VerifiedScope("a",0,ConfirmedFactWriter.Role.M02);
                var meal=new FactCodec.Meal(List.of(row),null);var writer=new ConfirmedFactWriter(store);
                writer.confirmMeal(owner,"first",time,time,meal);
                byte[] encoded=backup.create("a",pw);
                reject(()->backup.preview(encoded,"a","wrong candidate password".toCharArray()),"wrong pass");
                reject(()->backup.preview(encoded,"other",pw),"wrong profile");
                writer.confirmMeal(owner,"second",time,time,meal);
                var p=backup.preview(encoded,"a",pw);
                check(p.revision()==1 && p.epoch()==0 && p.meals()==1 && p.injections()==0,"consistent past copy");
                check(store.head("a").revision()==2,"preview never changes live");
                var notDb=WorkingBackupEnvelope.pack(new byte[]{1,2,3,4},pw);
                reject(()->backup.preview(notDb,"a",pw),"encrypted non-database");
                store.initializeProfile("foreign");
                reject(()->backup.create("a",pw),"no cross-profile copy");
                try(var f=java.nio.file.Files.list(c.getCacheDir().toPath().resolve("core-backup-stage"))) {
                    check(f.findAny().isEmpty(),"temporary plaintext removed");
                }
            } finally { java.util.Arrays.fill(pw,'\u0000'); }
            check(c.deleteDatabase(CoreFactLedger.DB),"cleanup");
            out.putString("result","PASS");out.putString("detail","encrypted SQLite; consistent past snapshot; wrong pass and profile refused; current database unchanged; private temporary cleanup");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError error) {
            c.deleteDatabase(CoreFactLedger.DB);
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(error));finish(Activity.RESULT_CANCELED,out);
        }
    }
}
