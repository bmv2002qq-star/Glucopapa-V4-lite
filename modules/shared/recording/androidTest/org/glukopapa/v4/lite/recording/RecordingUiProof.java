package org.glukopapa.v4.lite.recording;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Button;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
public final class RecordingUiProof{
    static void collect(View v,List<View> out){
        out.add(v);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),out);
    }
    static List<View> views(Activity a){var out=new ArrayList<View>();collect(a.getWindow().getDecorView(),out);return out;}
    static String waitText(Instrumentation i,Activity a,String prefix)throws Exception{
        long end=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<end){
            var found=new java.util.concurrent.atomic.AtomicReference<String>();
            i.runOnMainSync(()->{for(var v:views(a))if(v instanceof TextView t&&t.getText().toString().startsWith(prefix))found.set(t.getText().toString());});
            if(found.get()!=null)return found.get();Thread.sleep(100);
        }var observed=new java.util.ArrayList<String>();
        i.runOnMainSync(()->{for(var v:views(a))if(v instanceof TextView t){String txt=t.getText().toString();if(txt.startsWith("Результат не подтверждён")||txt.startsWith("Проверьте")||txt.startsWith("CORE недоступен")||txt.startsWith("База восстановлена"))observed.add(txt);}});
        throw new IllegalStateException("Missing text: "+prefix+"; safe UI status="+observed);
    }
    static void field(Instrumentation i,Activity a,String label,String value){
        i.runOnMainSync(()->{for(var v:views(a))if(v instanceof EditText e&&label.contentEquals(e.getContentDescription()==null?"":e.getContentDescription())){e.setText(value);return;}throw new AssertionError("Missing field "+label);});
    }
    static void tap(Instrumentation i,Activity a){
        i.runOnMainSync(()->{for(var v:views(a))if(v instanceof Button b&&b.getText().toString().equals("Записать выполненное тестовое событие")){
            if(!b.isEnabled()||!b.performClick())throw new AssertionError("Record not available");return;}throw new AssertionError("Missing record");});
    }
    public static String run(Instrumentation i,Context c,String owner,String link)throws Exception{
        Activity a=i.startActivitySync(new Intent().setComponent(new ComponentName(c,c.getPackageName()+".RecordActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            waitText(i,a,"Нет незавершённых операций");
            field(i,a,"Время прошлого события UTC","2026-01-01T00:10:00Z");
            // Empty required quantity must not reach CORE.
            tap(i,a);waitText(i,a,"Проверьте заполнение полей");
            if(owner.equals("M02")){
                field(i,a,"Фактическая порция","10");field(i,a,"Углеводы на 100 г/мл","2");
            }else{
                field(i,a,"Фактически записанное количество","1");field(i,a,"Явный ID тестовой еды (необязательно)",link);
            }
            tap(i,a);String fact=waitText(i,a,"Факт подтверждён CORE: ").substring("Факт подтверждён CORE: ".length());
            if(!fact.startsWith("synthetic-")||new HistoricalRecording(c,owner).hasPending())throw new IllegalStateException("Receipt not reconciled");
            i.runOnMainSync(()->{for(var v:views(a))if(v instanceof Button b&&b.getText().toString().equals("Записать выполненное тестовое событие")&&b.isEnabled())throw new AssertionError("Duplicate click enabled");});
            return fact;
        }finally{i.runOnMainSync(a::finish);}
    }
}
