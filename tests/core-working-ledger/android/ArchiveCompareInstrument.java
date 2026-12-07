package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class ArchiveCompareInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void require(boolean pass,String label){if(!pass)throw new AssertionError(label);}
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        char[] phrase="Temporary archive comparison fixture".toCharArray();
        try {
            require(Build.VERSION.SDK_INT==36&&"ranchu".equals(Build.HARDWARE)&&
                "org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Disposable only");
            try(var ledger=new CoreFactLedger(c)){
                String p="p";ledger.initializeProfile(p);
                require(ledger.head(p).equals(new CoreFactLedger.Head(0,0)),"Clean fixture only");
                var writer=new ConfirmedFactWriter(ledger);
                var owner=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M02);
                var line=new FactCodec.MealLine("r","compare-fixture","fixture","v1",FactCodec.Unit.G,
                    BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null));
                var meal=new FactCodec.Meal(List.of(line),null);var t=Instant.now();
                var helper=new WorkingLedgerBackup(c,ledger);
                writer.confirmMeal(owner,"a",t,t,meal);
                var common=helper.create(p,phrase);
                writer.confirmMeal(owner,"b",t,t,meal);
                var candidate=helper.create(p,phrase);var expected=candidate.clone();
                var restore=new WorkingLedgerRestore(c,ledger);
                restore.confirm(restore.prepare(common,p,phrase),phrase);
                owner=new ConfirmedFactWriter.VerifiedScope(p,1,ConfirmedFactWriter.Role.M02);
                writer.confirmMeal(owner,"c",t,t,meal);
                var before=ledger.head(p);
                var delta=helper.compare(candidate,p,phrase);
                require(delta.preview().revision()==2 && delta.comparison().equals(new WorkingLedgerBackup.Comparison(1,1,1,0)),
                    "Exact common, incoming-only and current-only counts expected");
                try(var review=restore.prepare(candidate,p,phrase)){
                    require(review.current().equals(before) && delta.comparison().equals(review.difference()),
                        "Restore review did not bind exact journal differences");
                }
                require(before.equals(ledger.head(p))&&Arrays.equals(candidate,expected),"Preview changed current journal or archive");
                var same=helper.compare(helper.create(p,phrase),p,phrase);
                require(same.comparison().equals(new WorkingLedgerBackup.Comparison(2,0,0,0)),"Self comparison is not exact");
            }
            out.putString("result","PASS");out.putString("detail","One common, one file-only and one journal-only fact; exact bytes and ledger epoch/revision unchanged");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);
        }finally{Arrays.fill(phrase,'\u0000');}
    }
}
