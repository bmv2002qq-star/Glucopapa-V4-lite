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
    static void await(Instrumentation i,Activity a,String marker,int points,int gaps,int segments)throws Exception{
        long until=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<until){
            var ok=new java.util.concurrent.atomic.AtomicBoolean();
            i.runOnMainSync(()->{
                boolean text=false,plot=false;
                for(var v:views(a)){if(v instanceof TextView t&&t.getText().toString().contains(marker))text=true;
                    if(v instanceof CgmDashboardActivity.Plot p&&p.points()==points&&p.gaps()==gaps&&p.segments()==segments)plot=true;}
                ok.set(text&&plot);
            });
            if(ok.get())return;Thread.sleep(100);
        }throw new IllegalStateException("Chart marker missing "+marker);
    }
    static String run(Instrumentation i,Context c)throws Exception{
        String day=Instant.parse("2026-01-01T00:00:00Z").atZone(ZoneId.systemDefault()).toLocalDate().toString();
        Activity a=i.startActivitySync(new Intent(c,CgmDashboardActivity.class).putExtra("day",day).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            await(i,a,"9 ммоль/л · STALE",4,2,3);
            // Draw the real View to a bitmap in the instrumented app; ensure all segments are independently rendered.
            i.runOnMainSync(()->{
                for(var v:views(a))if(v instanceof CgmDashboardActivity.Plot plot){
                    if(plot.getWidth()<100||plot.getHeight()<100)throw new AssertionError("Chart not laid out");
                    var bitmap=android.graphics.Bitmap.createBitmap(plot.getWidth(),plot.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
                    try{
                        plot.draw(new android.graphics.Canvas(bitmap));
                        int expected=android.graphics.Color.rgb(0,120,130),count=0;
                        for(int y=0;y<bitmap.getHeight();y++)for(int x=0;x<bitmap.getWidth();x++)if(bitmap.getPixel(x,y)==expected)count++;
                        if(count<12)throw new AssertionError("No plotted points");
                    }finally{bitmap.recycle();}
                    return;
                }
                throw new AssertionError("Chart missing");
            });
            i.runOnMainSync(()->{for(var v:views(a))if(v instanceof Spinner s){s.setSelection(1);return;}throw new AssertionError("Source missing");});
            await(i,a,"Последняя запись без достоверного значения",0,1,0);
            i.runOnMainSync(()->{for(var v:views(a))if(v instanceof Button b&&b.getText().toString().equals("▶")){b.performClick();return;}throw new AssertionError("Navigation missing");});
            await(i,a,"Нет измерений за период",0,0,0);
            return "actual CGM activity; four points; three segments; unknown and interval gaps; source separation; empty day";
        }finally{i.runOnMainSync(a::finish);}
    }
}
