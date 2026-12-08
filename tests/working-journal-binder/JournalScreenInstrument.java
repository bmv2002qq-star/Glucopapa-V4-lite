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
            if(ProbeServerPin.SPARSE){
                await(()->rows.getChildCount()==0 && more.isEnabled()
                    && status.getText().toString().equals("На загруженных страницах записей нет."),
                    "Projected empty page still has an advancing continuation");
                runOnMainSync(more::performClick);
                await(()->rows.getChildCount()==1 && !more.isEnabled()
                    && status.getText().toString().equals("Показано записей: 1")
                    && ((TextView)rows.getChildAt(0)).getText().toString().equals("00:01:40 · Еда"),
                    "Valid record beyond the raw scan limit");
            }else if(ProbeServerPin.LARGE){
                await(()->rows.getChildCount()==30 && more.isEnabled(),"First 30 entries");
                for(int step=2;step<=18;step++){
                    final int loaded=Math.min(531,step*30);
                    final int count=Math.min(loaded,120);
                    runOnMainSync(more::performClick);
                    await(()->rows.getChildCount()==count && more.isEnabled()==(loaded<531)
                        && (loaded<=120?status.getText().toString().equals("Показано записей: "+loaded):
                            status.getText().toString().startsWith("Загружено: "+loaded+".")),"Exact bounded page "+step);
                }
                await(()->((TextView)rows.getChildAt(119)).getText().toString().equals("00:08:50 · Еда")
                    && status.getText().toString().equals("Загружено: 531. На экране записи 412–531."),"Last entry past old cap");
            }else if(ProbeServerPin.RANGE){
                var totals=(TextView)root.findViewWithTag("journal-totals");
                var seven=(Button)root.findViewWithTag("journal-seven-days");
                var thirty=(Button)root.findViewWithTag("journal-thirty-days");
                var day=(Button)root.findViewWithTag("journal-one-day");
                await(()->rows.getChildCount()==2 && totals.getText().toString().equals("Записи еды: 2 · записи инъекций: 0"),"Day summary");
                runOnMainSync(seven::performClick);
                await(()->rows.getChildCount()==3 && totals.getText().toString().equals("Записи еды: 2 · записи инъекций: 1")
                    && ((TextView)rows.getChildAt(0)).getText().toString().startsWith("2025-12-26"),"Seven local dates, earlier boundary excluded");
                runOnMainSync(thirty::performClick);
                await(()->rows.getChildCount()==5 && totals.getText().toString().equals("Записи еды: 2 · записи инъекций: 3")
                    && ((TextView)rows.getChildAt(0)).getText().toString().startsWith("2025-12-03"),"Thirty local dates, outside bounds excluded");
                runOnMainSync(day::performClick);
                await(()->rows.getChildCount()==2 && totals.getText().toString().equals("Записи еды: 2 · записи инъекций: 0")
                    && ((TextView)rows.getChildAt(0)).getText().toString().equals("00:00:00 · Еда"),"Switching period resets totals and rows");
            }else{
            await(()->rows.getChildCount()==1 && more.isEnabled() &&
                ((TextView)rows.getChildAt(0)).getText().toString().equals("00:00:00 · Еда"),"First real page in UI");
            runOnMainSync(more::performClick);
            await(()->rows.getChildCount()==2 && !more.isEnabled() &&
                ((TextView)rows.getChildAt(1)).getText().toString().equals("00:00:01 · Еда") &&
                status.getText().toString().equals("Показано записей: 2"),"Second page appends");
            }
            await(()->(screen.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0,"Protected display");
            runOnMainSync(screen::finish);
            await(()->rows.getChildCount()==0 && status.getText().length()==0,"Clears displayed data after stop");
            report.putString("result","PASS");
            report.putString("detail",ProbeServerPin.SPARSE?"Empty projected page is not an empty day; next bounded page retrieves the record":ProbeServerPin.LARGE?
                "531 real SQLite entries through cursor pages; 120 maximum onscreen; last entry visible; cleared on stop":
                ProbeServerPin.RANGE?"Exact inclusive local day, 7-day and 30-day windows; record counts reset on switch; no future rows":
                "pinned CORE; actual first and second page in M01; screen capture blocked; clears on stop");
            finish(Activity.RESULT_OK,report);
        } catch(Exception|AssertionError e) {
            report.putString("result","FAIL");
            report.putString("reason",e.toString());
            finish(Activity.RESULT_CANCELED,report);
        }
    }
}
