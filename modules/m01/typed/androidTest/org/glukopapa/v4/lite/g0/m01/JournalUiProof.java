package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Button;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Real activity view-tree proof, synthetic data only. */
final class JournalUiProof {
    static void collect(View v,List<String> out){
        if(v instanceof TextView t)out.add(t.getText().toString());
        if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),out);
    }
    static List<String> texts(Instrumentation instr,Activity a){
        AtomicReference<List<String>> ref=new AtomicReference<>();
        instr.runOnMainSync(()->{var out=new ArrayList<String>();collect(a.getWindow().getDecorView(),out);ref.set(out);});
        return ref.get();
    }
    static List<String> await(Instrumentation instr,Activity a,String marker)throws Exception{
        long deadline=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<deadline){
            var out=texts(instr,a);
            if(out.stream().anyMatch(x->x.contains(marker)))return out;
            Thread.sleep(100);
        }
        throw new IllegalStateException("Missing visible marker: "+marker);
    }
    static boolean tap(View v,String label){
        if(v instanceof Button b&&b.getText().toString().equals(label)){b.performClick();return true;}
        if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)if(tap(g.getChildAt(i),label))return true;
        return false;
    }
    static void click(Instrumentation instr,Activity a,String label){
        instr.runOnMainSync(()->{if(!tap(a.getWindow().getDecorView(),label))throw new AssertionError("Missing button: "+label);});
    }
    static void dialogClick(Instrumentation instr,Activity a,int which,String label)throws Exception{
        long deadline=android.os.SystemClock.uptimeMillis()+10000;
        while(android.os.SystemClock.uptimeMillis()<deadline){
            var clicked=new java.util.concurrent.atomic.AtomicBoolean();
            instr.runOnMainSync(()->{
                var dialog=((JournalActivity)a).activeConfirmation();
                if(dialog==null||!dialog.isShowing())return;
                var button=dialog.getButton(which);
                if(button==null||!button.isEnabled()||!label.equalsIgnoreCase(button.getText().toString()))return;
                clicked.set(button.performClick());
            });
            if(clicked.get()){instr.waitForIdleSync();return;}
            Thread.sleep(100);
        }
        throw new IllegalStateException("Actual dialog button unavailable: "+label);
    }
    static String voidUi(Instrumentation instr,Context c,String factId)throws Exception{
        String day=Instant.parse("2026-01-01T00:00:00Z").atZone(ZoneId.systemDefault()).toLocalDate().toString();
        Intent intent=new Intent(c,JournalActivity.class).putExtra("day",day).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity a=instr.startActivitySync(intent);
        var period=new org.glukopapa.v4.lite.journal.JournalReport.Period(
            Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"));
        try{
            await(instr,a,"Ревизия 11");
            click(instr,a,"Аннулировать запись");dialogClick(instr,a,android.content.DialogInterface.BUTTON_NEGATIVE,"Отмена");
            if(TypedJournalClient.read(c,period).revision()!=11||new VoidIntent(c).pending()!=null)
                throw new IllegalStateException("Cancel mutated history");
            // A date/refresh transition invalidates the open confirmation before any intent is created.
            click(instr,a,"Аннулировать запись");
            instr.runOnMainSync(()->{
                if(((JournalActivity)a).activeConfirmation()==null)throw new AssertionError("Confirmation absent");
                if(!tap(a.getWindow().getDecorView(),"Обновить"))throw new AssertionError("Refresh absent");
            });
            await(instr,a,"Ревизия 11");
            instr.runOnMainSync(()->{
                var d=((JournalActivity)a).activeConfirmation();
                if(d!=null&&d.isShowing())throw new AssertionError("Stale dialog visible");
            });
            if(TypedJournalClient.read(c,period).revision()!=11||new VoidIntent(c).pending()!=null)
                throw new IllegalStateException("Refresh created stale intent");
            click(instr,a,"Аннулировать запись");dialogClick(instr,a,android.content.DialogInterface.BUTTON_POSITIVE,"Аннулировать");
            await(instr,a,"Аннулирование подтверждено квитанцией CORE");
            await(instr,a,"Ревизия 12");
            var s=TypedJournalClient.read(c,period);
            if(s.revision()!=12||s.report().rows().stream().filter(f->f.id().equals(factId)&&
                f.state()==org.glukopapa.v4.lite.journal.JournalReport.State.VOIDED).count()!=1||new VoidIntent(c).pending()!=null)
                throw new IllegalStateException("UI correction not reconciled");
            return "actual dialog cancel no write; confirmed void; matched receipt; refreshed revision";
        }finally{instr.runOnMainSync(a::finish);}
    }
    static String run(Instrumentation instr,Context c,boolean denied)throws Exception{
        String day=Instant.parse("2026-01-01T00:00:00Z").atZone(ZoneId.systemDefault()).toLocalDate().toString();
        Intent intent=new Intent(c,JournalActivity.class).putExtra("day",day).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity a=instr.startActivitySync(intent);
        try{
            if(denied){
                var out=await(instr,a,"Журнал недоступен");
                if(out.stream().anyMatch(x->x.contains("Ревизия ")||x.contains("Запись укола")||x.contains("АННУЛИРОВАНО")))
                    throw new IllegalStateException("Stale data visible after denial");
                return "actual activity; denied; no stale rows";
            }
            var out=await(instr,a,"АННУЛИРОВАНО");
            if(out.stream().noneMatch(x->x.contains("Исправленная запись · версия 2"))||
                out.stream().noneMatch(x->x.contains("Полнота реальной истории не подтверждена"))||
                out.stream().noneMatch(x->x.contains("Ревизия 7")))
                throw new IllegalStateException("Missing corrected screen content");
            click(instr,a,"▶");await(instr,a,"Нет записей за выбранный день");
            click(instr,a,"◀");await(instr,a,"АННУЛИРОВАНО");
            click(instr,a,"Обновить");await(instr,a,"АННУЛИРОВАНО");
            return "actual activity; corrected and voided rows; date navigation; empty day; refresh";
        }finally{instr.runOnMainSync(a::finish);}
    }
}
