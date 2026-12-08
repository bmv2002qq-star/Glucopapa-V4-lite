package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import static org.glukopapa.v4.lite.working.WorkingCgmStore.*;

public final class CgmBatchInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
    private static Sample sample(String event,String value,long at,long received) {
        return new Sample(event,new BigDecimal(value),Unit.MG_DL,at,received);
    }
    @Override public void onStart() {
        var context=getTargetContext();
        var result=new Bundle();
        try {
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName()),"Disposable package only");
            var source=new Source("fixture.source","fixture.source.storage","a".repeat(64),1,"fixture-release-1","1".repeat(64));
            var existing=sample("first","123",1000,1100);
            var newRow=sample("second","121.5",1200,1350);
            var conflict=sample("first","122",1000,1150);
            var replay=sample("first","123.0",1000,1150);
            String profile="batch";
            try(var store=new WorkingCgmStore(context)) {
                check(store.remember(profile,source,existing)==Disposition.INSERTED,"Seed original");
                check(store.rememberBatch(profile,source,List.of(newRow,conflict)).equals(
                    new BatchResult(BatchState.CONFLICT,0,0)),"Late conflict");
            }
            try(var store=new WorkingCgmStore(context)) {
                check(store.window(profile,source,1,2000,10).samples().equals(List.of(existing)),"Whole batch rolled back");
                check(store.rememberBatch(profile,source,List.of(newRow,newRow)).state()==BatchState.INVALID_BATCH,
                    "Reject duplicate key within batch");
                check(store.rememberBatch(profile,source,Collections.nCopies(257,newRow)).state()==BatchState.INVALID_BATCH,
                    "Reject oversized batch");
                check(store.window(profile,source,1,2000,10).samples().equals(List.of(existing)),"Invalid batches did not write");
                check(store.rememberBatch(profile,source,List.of(newRow,replay)).equals(
                    new BatchResult(BatchState.APPLIED,1,1)),"One insert, one exact replay");
            }
            try(var store=new WorkingCgmStore(context)) {
                check(store.window(profile,source,1,2000,10).samples().equals(List.of(newRow,existing)),
                    "Only applied batch visible after reopen, with original receipt time");
            }
            result.putString("result","PASS");
            result.putString("detail","Late conflict rolls back; bounded batch rejects ambiguous keys; exact replay keeps the first receipt.");
            finish(Activity.RESULT_OK,result);
        } catch(Exception|AssertionError e) {
            result.putString("result","FAIL");result.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
