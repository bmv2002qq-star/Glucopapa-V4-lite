package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class NativeRestoreReceiptInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean yes,String phase){if(!yes)throw new AssertionError(phase);}
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        if(!"org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName())
            || !"ranchu".equals(Build.HARDWARE) || Build.VERSION.SDK_INT!=36){
            finish(Activity.RESULT_CANCELED,out);return;
        }
        char[] phrase="QA local receipt phrase".toCharArray();
        byte[] selected=null,read=null;
        try {
            var recovery=c.getNoBackupFilesDir().toPath().resolve("pre-restore-ledger");
            final String profile="qa-receipt";
            final Instant time=Instant.parse("2026-01-04T12:00:00Z");
            List<String> canonical;
            String name, precedingId, operation;
            var line=new FactCodec.MealLine("a","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
            var meal=new FactCodec.Meal(List.of(line),null);
            try(var ledger=new CoreFactLedger(c)){
                check(ledger.head(profile)==null,"Clean isolated ledger required");
                ledger.initializeProfile(profile);
                var live=ledger.getWritableDatabase();
                canonical=QaLedgerBackup.schema(live);
                var writer=new ConfirmedFactWriter(ledger);
                var scope=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02);
                var first=writer.confirmMeal(scope,"qa-first",time,time,meal);
                writer.confirmInjection(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M03),
                        "qa-second",time,time,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,first.factId()));
                selected=new WorkingLedgerBackup(c,ledger).create(profile,phrase);
                precedingId=writer.confirmMeal(scope,"qa-third",time,time,meal).factId();
                live.execSQL(QaLedgerBackup.DDL);
                var restore=new QaLedgerRestore(c,ledger,canonical);
                live.execSQL("CREATE TEMP TRIGGER qa_receipt_failure BEFORE INSERT ON main.qa_restore_receipt "
                        +"BEGIN SELECT RAISE(ABORT,'qa-native-receipt-failure'); END");
                try(var review=restore.prepare(selected,profile,phrase)){
                    try {
                        restore.confirm(review,phrase);
                        throw new AssertionError("Fault injection unexpectedly committed");
                    } catch(IOException expected){
                        check(expected.getCause()!=null && expected.getCause().getMessage().contains("qa-native-receipt-failure"),
                                "Expected exact SQLite receipt INSERT refusal");
                    }
                }finally{live.execSQL("DROP TRIGGER temp.qa_receipt_failure");}
                check(ledger.head(profile).equals(new CoreFactLedger.Head(0,3)),"Old head survives declined receipt");
                try(var rows=live.rawQuery("SELECT count(*) FROM qa_restore_receipt",null)){
                    check(rows.moveToFirst() && rows.getLong(0)==0,"No durable receipt on rollback");
                }
                try(var review=restore.prepare(selected,profile,phrase)){
                    var result=restore.confirm(review,phrase);
                    check(result.restoredRevision()==2 && result.newEpoch()==1,"Restore must commit exact head");
                    name=result.protectedOriginalName();
                    operation=review.operationId();
                }
            }
            try(var reopened=new CoreFactLedger(c)){
                check(reopened.head(profile).equals(new CoreFactLedger.Head(1,2)),"Durable restored epoch and revision");
                var restore=new QaLedgerRestore(c,reopened,canonical);
                var orphan=ProtectedOriginalFile.publish(recovery,selected);
                Files.setLastModifiedTime(orphan,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()+60000));
                read=restore.receiptOriginal(profile,operation,phrase);
                check(Arrays.equals(read,Files.readAllBytes(recovery.resolve(name))),"Receipt selects exact original, not newer file");
                var qaBackup=new QaLedgerBackup(c,reopened,canonical);
                try(var material=qaBackup.material(read,profile,phrase)){
                    check(material.preview().epoch()==0 && material.preview().revision()==3
                            && material.facts().get(2).id().equals(precedingId),"Read-back is the specific old history");
                    check(material.facts().get(1).linked().equals(material.facts().get(0).id()),"Old link retained");
                }
                Files.write(recovery.resolve(name),selected);
                try {
                    restore.receiptOriginal(profile,operation,phrase);
                    throw new AssertionError("Tampered original should not fall back");
                } catch(IOException denied) {
                    check("Receipt digest mismatch".equals(denied.getMessage()),"Expected exact digest refusal");
                }
                check(reopened.head(profile).equals(new CoreFactLedger.Head(1,2)),"Resolver does not alter journal");
            }
            out.putString("result","PASS");
            out.putString("detail","Failed receipt insert rolled back; real V1 receipt survived reopen; exact original selected and tamper refused");
        }catch(Exception|AssertionError failure){out.putString("phase",failure.getClass().getSimpleName()+": "+failure.getMessage());}
        finally {
            Arrays.fill(phrase,'\u0000');
            if(selected!=null)Arrays.fill(selected,(byte)0);
            if(read!=null)Arrays.fill(read,(byte)0);
        }
        finish(out.containsKey("result")?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
}
