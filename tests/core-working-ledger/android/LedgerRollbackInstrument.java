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

public class LedgerRollbackInstrument extends Instrumentation {
    protected boolean lateReceipt() { return false; }
    private static final String LATE="qa_late_receipt_refusal";
    private static final String BLOCK="fixture_rollback_after_delete";
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String phase) {if(!ok)throw new AssertionError(phase);}
    private static void facts(WorkingLedgerBackup.Material expected,WorkingLedgerBackup.Material actual){
        check(expected.preview().equals(actual.preview()),"Ledger head and counts");
        var left=expected.facts();var right=actual.facts();
        check(left.size()==right.size(),"Fact count");
        for(int i=0;i<left.size();i++){
            var a=left.get(i);var b=right.get(i);
            check(a.id().equals(b.id()) && a.digest().equals(b.digest()) && a.epoch()==b.epoch()
                && a.revision()==b.revision() && java.util.Objects.equals(a.linked(),b.linked())
                && Arrays.equals(a.payload(),b.payload()),"Durable fact");
        }
    }
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        char[] phrase="FixtureRollbackOnly2026".toCharArray();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Isolated test only");
            final String p="rollback-fixture";
            final Instant t=Instant.parse("2026-01-02T12:00:00Z");
            var line=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var meal=new FactCodec.Meal(List.of(line),null);
            WorkingLedgerBackup.Material before;
            try(var ledger=new CoreFactLedger(c)){
                check(ledger.head(p)==null,"Empty isolated DB required");
                ledger.initializeProfile(p);
                var writer=new ConfirmedFactWriter(ledger);
                var mealRole=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M02);
                var shotRole=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M03);
                var first=writer.confirmMeal(mealRole,"first",t,t,meal);
                writer.confirmInjection(shotRole,"second",t,t,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,
                    BigDecimal.ONE,first.factId()));
                var backup=new WorkingLedgerBackup(c,ledger);
                byte[] selected=backup.create(p,phrase);
                check(writer.confirmMeal(mealRole,"third",t,t,meal).revision()==3,"Current history must differ");
                before=backup.material(backup.create(p,phrase),p,phrase);
                var restore=new WorkingLedgerRestore(c,ledger);
                try(var review=restore.prepare(selected,p,phrase)){
                    var db=ledger.getWritableDatabase();
                    if(lateReceipt()) {
                        db.execSQL("CREATE TEMP TABLE gp4_fixture_receipt(epoch INTEGER NOT NULL CONSTRAINT "+LATE+" CHECK(epoch<0))");
                        db.execSQL("CREATE TEMP TRIGGER gp4_fixture_fault AFTER UPDATE OF epoch ON main.core_profile "
                            +"WHEN NEW.epoch>OLD.epoch AND (SELECT count(*) FROM main.core_fact)=2 "
                            +"BEGIN INSERT INTO gp4_fixture_receipt VALUES(NEW.epoch); END");
                    } else {
                        db.execSQL("CREATE TEMP TRIGGER gp4_fixture_fault BEFORE INSERT ON main.core_fact "
                            +"WHEN (SELECT count(*) FROM main.core_fact)=0 "
                            +"BEGIN SELECT RAISE(ABORT,'"+BLOCK+"'); END");
                    }
                    try{
                        restore.confirm(review,phrase);
                        throw new AssertionError("Restore did not roll back");
                    }catch(IOException denied){
                        var cause=denied.getCause();
                        check(cause!=null && cause.getMessage()!=null && cause.getMessage().contains(lateReceipt()?LATE:BLOCK),
                              "Expected exact failure after the old records were removed");
                        if(lateReceipt()) try(var rows=db.rawQuery("SELECT count(*) FROM temp.gp4_fixture_receipt",null)) {
                            check(rows.moveToFirst() && rows.getCount()==1 && rows.getLong(0)==0,"No late receipt committed");
                        }
                    }finally{
                        db.execSQL("DROP TRIGGER IF EXISTS temp.gp4_fixture_fault");
                        if(lateReceipt())db.execSQL("DROP TABLE IF EXISTS temp.gp4_fixture_receipt");
                    }
                }
            }
            try(var reopened=new CoreFactLedger(c)){
                var backup=new WorkingLedgerBackup(c,reopened);
                facts(before,backup.material(backup.create(p,phrase),p,phrase));
                var restore=new WorkingLedgerRestore(c,reopened);
                facts(before,backup.material(restore.verifiedOriginal(p,phrase),p,phrase));
            }
            out.putString("result","PASS");
            out.putString("detail",lateReceipt()?
                "Late receipt constraint rolled back replaced facts and epoch; original retained; no receipt committed":
                "SQLite fault after delete aborted transaction; fresh connection retained exact linked facts and epoch; encrypted original validated");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }finally{Arrays.fill(phrase,'\u0000');}
    }
}
