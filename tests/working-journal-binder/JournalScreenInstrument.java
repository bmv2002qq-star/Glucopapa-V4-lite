package org.glukopapa.v4.lite.m01;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class JournalScreenInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private void await(BooleanSupplier condition,String message) {
        long until=SystemClock.elapsedRealtime()+12_000;
        while(SystemClock.elapsedRealtime()<until) {
            var ok=new AtomicBoolean();
            runOnMainSync(()->ok.set(condition.getAsBoolean()));
            if(ok.get()) return;
            SystemClock.sleep(50);
        }
        throw new AssertionError(message);
    }
    @Override public void onStart() {
        var report=new Bundle();
        try {
            var screen=startActivitySync(new Intent(getTargetContext(),ProbeJournalActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            var root=screen.getWindow().getDecorView();
            var rows=(LinearLayout)root.findViewWithTag("journal-rows");
            var more=(Button)root.findViewWithTag("journal-more");
            var status=(TextView)root.findViewWithTag("journal-status");
            await(()->rows.getChildCount()==1 && more.isEnabled() &&
                ((TextView)rows.getChildAt(0)).getText().toString().equals("00:00:00 · Еда"),"First real page in UI");
            runOnMainSync(more::performClick);
            await(()->rows.getChildCount()==2 && !more.isEnabled() &&
                ((TextView)rows.getChildAt(1)).getText().toString().equals("00:00:01 · Еда") &&
                status.getText().toString().equals("Показано записей: 2"),"Second page appends");
            await(()->(screen.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0,"Protected display");
            runOnMainSync(screen::finish);
            await(()->rows.getChildCount()==0 && status.getText().length()==0,"Clears displayed data after stop");
            report.putString("result","PASS");
            report.putString("detail","pinned CORE; actual first and second page in M01; screen capture blocked; clears on stop");
            finish(Activity.RESULT_OK,report);
        } catch(Exception|AssertionError e) {
            report.putString("result","FAIL");
            report.putString("reason",e.toString());
            finish(Activity.RESULT_CANCELED,report);
        }
    }
}
