package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import java.time.Instant;
import java.time.ZoneId;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.wire.FactWire;
final class HistoricalEditorProof{
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static EditText find(View v,String label){
        if(v instanceof EditText e&&label.contentEquals(e.getContentDescription()==null?"":e.getContentDescription()))return e;
        if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++){var e=find(g.getChildAt(i),label);if(e!=null)return e;}
        return null;
    }
    static void action(Instrumentation instr,JournalActivity a,int which,String field,String value)throws Exception{
        long end=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<end){
            var done=new java.util.concurrent.atomic.AtomicBoolean();
            instr.runOnMainSync(()->{
                var d=a.activeEditor();if(d==null||!d.isShowing())return;
                if(field!=null){var e=find(d.getWindow().getDecorView(),field);if(e==null)throw new AssertionError("Missing field");e.setText(value);}
                var b=d.getButton(which);if(b!=null&&b.isEnabled())done.set(b.performClick());
            });
            if(done.get()){instr.waitForIdleSync();return;}Thread.sleep(100);
        }
        throw new IllegalStateException("Editor button unavailable");
    }
    static String run(Instrumentation instr,Context c,String meal)throws Exception{
        String day=Instant.parse("2026-01-01T00:00:00Z").atZone(ZoneId.systemDefault()).toLocalDate().toString();
        var a=(JournalActivity)instr.startActivitySync(new Intent(c,JournalActivity.class).putExtra("day",day).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            JournalUiProof.await(instr,a,"Ревизия 17");
            // The linked injection occurred at 00:00, the active meal at 00:00:01.
            // Find the exact row button using its fact ID tag instead of relying on display order.
            click(instr,a,meal);
            action(instr,a,android.content.DialogInterface.BUTTON_NEGATIVE,null,null);
            check(CorrectionDetailClient.read(c,meal,0,3).detail().snapshotRevision()==17,"Cancel no write");
            click(instr,a,meal);
            action(instr,a,android.content.DialogInterface.BUTTON_POSITIVE,"Записанные углеводы, г","0,50");
            try{JournalUiProof.await(instr,a,"Исправление подтверждено квитанцией CORE");}
            catch(Exception e){
                var current=CorrectionDetailClient.read(c,meal,0,4);
                throw new IllegalStateException("Editor receipt marker missing; current="+current.status()+
                    "; pending="+(new VoidIntent(c).pending()!=null)+"; visible="+JournalUiProof.texts(instr,a),e);
            }
            JournalUiProof.await(instr,a,"Ревизия 18");
            var d=CorrectionDetailClient.read(c,meal,0,4).detail();
            var m=((FactWire.MealData)d.envelope().payload()).meal();
            check(m.totals().carbsG().compareTo(new BigDecimal("0.50"))==0&&m.totals().proteinG()==null&&
                new VoidIntent(c).pending()==null,"Editor preserved unknown and committed once");
            return "actual editor cancel; explicit recorded value; unknown preserved; receipt and refresh";
        }finally{instr.runOnMainSync(a::finish);}
    }
    static void click(Instrumentation instr,JournalActivity a,String fact){
        instr.runOnMainSync(()->{
            View v=a.getWindow().getDecorView().findViewWithTag("edit:"+fact);
            if(v==null||!v.performClick())throw new AssertionError("Missing exact edit button");
        });
    }
}
