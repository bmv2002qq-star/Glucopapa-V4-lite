package org.glukopapa.v4.lite.research;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.widget.*;
import android.os.Bundle;
public final class InputInventoryProof{
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static void await(Instrumentation i,Activity a,String marker)throws Exception{
        long deadline=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<deadline){
            var ok=new java.util.concurrent.atomic.AtomicBoolean();
            i.runOnMainSync(()->ok.set(((TextView)a.getWindow().getDecorView().findViewWithTag("status")).getText().toString().contains(marker)));
            if(ok.get())return;Thread.sleep(100);
        }throw new IllegalStateException("Missing UI marker "+marker);
    }
    public static String run(Instrumentation i,Context c,String mode)throws Exception{
        Activity a=i.startActivitySync(new Intent(c,InputInventoryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            await(i,a,"Снимок не запрошен");
            i.runOnMainSync(()->((Button)a.getWindow().getDecorView().findViewWithTag("read")).performClick());
            await(i,a,"Некорректный период");
            i.runOnMainSync(()->{
                var root=a.getWindow().getDecorView();
                ((EditText)root.findViewWithTag("date")).setText("2026-01-01");
                ((Button)root.findViewWithTag("read")).performClick();
            });
            if("enabled".equals(mode)||"restored".equals(mode)){
                await(i,a,"Статус: UNKNOWN");await(i,a,"Доступных записей: 1");await(i,a,"SETTINGS_NOT_PROVEN");
                await(i,a,"restored".equals(mode)?"Эпоха: 1":"Эпоха: 0");
                await(i,a,"restored".equals(mode)?"Ревизия: 4":"Ревизия: 3");
                var forged=new Bundle();forged.putString("status","MODEL_ESTIMATE");forged.putDouble("value",42);
                check(InputInventoryActivity.render(forged,"COB",0,"a","b").contains("неподтверждённый"),"Unexpected numerical result");
            }else{await(i,a,"Недоступно: DISABLED");}
            return "actual model metadata UI "+mode;
        }finally{i.runOnMainSync(a::finish);}
    }
}
