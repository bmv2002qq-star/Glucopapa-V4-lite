package org.glukopapa.v4.lite.g0.core;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Spinner;
import android.widget.Button;
import java.time.*;
import java.util.*;
final class CgmDashboardProof{
    static void collect(View v,List<View> out){out.add(v);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),out);}
    static List<View> views(Activity a){var list=new ArrayList<View>();collect(a.getWindow().getDecorView(),list);return list;}
    static void await(Instrumentation i,Activity a,String marker,int points,int gaps)throws Exception{
        long until=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<until){
            var ok=new java.util.concurrent.atomic.AtomicBoolean();
            i.runOnMainSync(()->{
                boolean text=false,plot=false;
                for(var v:views(a)){if(v instanceof TextView t&&t.getText().toString().contains(marker))text=true;
                    if(v instanceof CgmDashboardActivity.Plot p&&p.points()==points&&p.gaps()==gaps)plot=true;}
                ok.set(text&&plot);
            });
            if(ok.get())return;Thread.sleep(100);
        }throw new IllegalStateException("Chart marker missing "+marker);
    }
    static String run(Instrumentation i,Context c)throws Exception{
        String day=Instant.parse("2026-01-01T00:00:00Z").atZone(ZoneId.systemDefault()).toLocalDate().toString();
        Activity a=i.startActivitySync(new Intent(c,CgmDashboardActivity.class).putExtra("day",day).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            await(i,a,"Последняя запись без достоверного значения",0,1);
            i.runOnMainSync(()->{for(var v:views(a))if(v instanceof Spinner s){s.setSelection(1);return;}throw new AssertionError("Source missing");});
            await(i,a,"Точек: 0",0,1);
            i.runOnMainSync(()->{for(var v:views(a))if(v instanceof Button b&&b.getText().toString().equals("▶")){b.performClick();return;}throw new AssertionError("Navigation missing");});
            await(i,a,"Нет измерений за период",0,0);
            return "actual CGM activity; conflicting and unknown data not drawn; source separation; empty day";
        }finally{i.runOnMainSync(a::finish);}
    }
}
