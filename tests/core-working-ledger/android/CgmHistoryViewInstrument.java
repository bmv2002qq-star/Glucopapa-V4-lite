package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public final class CgmHistoryViewInstrument extends Instrumentation {
    private static final Instant FROM=Instant.ofEpochMilli(1000),TO=Instant.ofEpochMilli(9000);
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    private static Bitmap render(WorkingCgmHistoryView view){
        Bitmap b=Bitmap.createBitmap(400,300,Bitmap.Config.ARGB_8888);
        view.layout(0,0,400,300);
        view.draw(new Canvas(b));return b;
    }
    private static boolean colorNear(Bitmap b,int x,int y){
        for(int a=x-2;a<=x+2;a++)for(int c=y-2;c<=y+2;c++){
            int v=b.getPixel(a,c);
            if(Color.alpha(v)>128 && Color.red(v)<20 && Color.green(v)>90 && Color.blue(v)>90)return true;
        }
        return false;
    }
    @Override public void onStart(){
        var context=getTargetContext();var result=new Bundle();
        try {
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),"Disposable API36 only");
            var source=new WorkingCgmStore.Source("fixture.source","fixture.data","a".repeat(64),12,"fixture-release-12","1".repeat(64));
            WorkingCgmProjection.Result data,blocked,empty,unusable,mixed;
            try(var store=new WorkingCgmStore(context)){
                for(long time:new long[]{2000,3000,7000,8000})store.remember("render",source,new WorkingCgmStore.Sample(
                    "sample-"+time,new BigDecimal("5"),WorkingCgmStore.Unit.MMOL_L,time,time+300));
                var now=Instant.ofEpochMilli(10000);
                data=WorkingCgmProjection.read(store,"render",Optional.of(source),FROM,TO,now,Duration.ofMillis(1500),Duration.ofMillis(1000),16);
                blocked=WorkingCgmProjection.read(store,"render",Optional.empty(),FROM,TO,now,Duration.ofMillis(1500),Duration.ofMillis(1000),16);
                empty=WorkingCgmProjection.read(store,"empty",Optional.of(source),FROM,TO,now,Duration.ofMillis(1500),Duration.ofMillis(1000),16);
                for(String id:new String[]{"conflict-a","conflict-b"})
                    store.remember("conflicts",source,new WorkingCgmStore.Sample(id,new BigDecimal("5"),
                        WorkingCgmStore.Unit.MMOL_L,2000,2300));
                unusable=WorkingCgmProjection.read(store,"conflicts",Optional.of(source),FROM,TO,now,Duration.ofMillis(1500),Duration.ofMillis(1000),16);
                check(unusable.status()==WorkingCgmProjection.Status.LOCAL_ROWS_UNUSABLE && unusable.graph().isEmpty(),
                    "Only conflicting rows must not expose a graph");
                check(empty.status()==WorkingCgmProjection.Status.NO_LOCAL_ROWS,"Different status for a genuinely empty local window");
                for(long at:new long[]{2000,3000})store.remember("mixed",source,new WorkingCgmStore.Sample(
                    "prior-"+at,new BigDecimal("5"),WorkingCgmStore.Unit.MMOL_L,at,at+300));
                for(String id:new String[]{"last-a","last-b"})store.remember("mixed",source,new WorkingCgmStore.Sample(
                    id,new BigDecimal("5"),WorkingCgmStore.Unit.MMOL_L,7000,7300));
                mixed=WorkingCgmProjection.read(store,"mixed",Optional.of(source),FROM,TO,now,Duration.ofMillis(1500),Duration.ofMillis(1000),16);
                check(mixed.graph().orElseThrow().latest().mmolL()==null,
                    "An earlier valid sample must not substitute for the latest conflicting sample");
            }
            Throwable[] error={null};
            runOnMainSync(()->{
                try {
                    var view=new WorkingCgmHistoryView(context);
                    view.showHistory(data,new WorkingCgmProjection.Request("render",Optional.of(source),FROM,TO));
                    String label=view.getContentDescription().toString();
                    check(label.contains("Точек: 4. Разрывов: 1.") && label.contains("устарело"),"Accessible gap and freshness");
                    var bitmap=render(view);
                    // Same value on both segments: interior pixels are present only inside a segment.
                    check(colorNear(bitmap,111,141) && colorNear(bitmap,321,141),"Both segments render");
                    check(!colorNear(bitmap,216,141),"No line is drawn across the gap");
                    bitmap.recycle();
                    view.showHistory(data,new WorkingCgmProjection.Request("render",Optional.of(source),FROM.plusMillis(1),TO));
                    check(view.getContentDescription().toString().contains("для этого периода не загружена"),"Previous interval is refused");
                    bitmap=render(view);
                    check(!colorNear(bitmap,111,141) && !colorNear(bitmap,321,141),"Previous period leaves no plotted points");
                    bitmap.recycle();
                    view.showHistory(empty,new WorkingCgmProjection.Request("empty",Optional.of(source),FROM,TO.plusMillis(1)));
                    check(view.getContentDescription().toString().contains("для этого периода не загружена"),
                        "An old empty result cannot classify a new period");
                    var changed=new WorkingCgmStore.Source("fixture.source","fixture.data","b".repeat(64),12,"fixture-release-12","1".repeat(64));
                    view.showHistory(data,new WorkingCgmProjection.Request("render",Optional.of(changed),FROM,TO));
                    check(view.getContentDescription().toString().contains("Источник или профиль изменился"),"Different signer rejected");
                    bitmap=render(view);check(!colorNear(bitmap,111,141),"No points after source switch");bitmap.recycle();
                    view.showHistory(data,new WorkingCgmProjection.Request("other",Optional.of(source),FROM,TO));
                    check(view.getContentDescription().toString().contains("Источник или профиль изменился"),"Different profile rejected");
                    view.showHistory(data,new WorkingCgmProjection.Request("render",Optional.empty(),FROM,TO));
                    check(view.getContentDescription().toString().contains("Источник или профиль изменился"),"Source revoked before display is rejected");
                    view.showHistory(mixed,new WorkingCgmProjection.Request("mixed",Optional.of(source),FROM,TO));
                    check(view.getContentDescription().toString().contains("Последняя запись непригодна"),"Latest conflict is explained");
                    bitmap=render(view);
                    check(colorNear(bitmap,111,141) && !colorNear(bitmap,321,141),"Earlier segment only, no conflicting point");
                    bitmap.recycle();
                    view.showHistory(unusable,new WorkingCgmProjection.Request("conflicts",Optional.of(source),FROM,TO));
                    check(view.getContentDescription().toString().contains("ни одна не пригодна"),"Explicit unusable history status");
                    bitmap=render(view);check(!colorNear(bitmap,111,141),"Conflicting history clears previous pixels");bitmap.recycle();
                    view.showHistory(empty,new WorkingCgmProjection.Request("empty",Optional.of(source),FROM,TO));
                    check(view.getContentDescription().toString().contains("Нет локальных записей"),"Empty history is distinguished");
                    view.showHistory(data,new WorkingCgmProjection.Request("render",Optional.of(source),FROM,TO));
                    view.showHistory(blocked,new WorkingCgmProjection.Request("render",Optional.empty(),FROM,TO));
                    check(view.getContentDescription().toString().contains("не подтверждён"),"Explicit unapproved status");
                    bitmap=render(view);check(!colorNear(bitmap,111,141),"Unapproved replaces previous pixels");bitmap.recycle();
                    view.showHistory(data,new WorkingCgmProjection.Request("render",Optional.of(source),FROM,TO));
                    view.onDetachedFromWindow();
                    bitmap=render(view);check(!colorNear(bitmap,321,141),"Detach removes previous history");bitmap.recycle();
                }catch(Throwable t){error[0]=t;}
            });
            if(error[0]!=null)throw new AssertionError("Native view",error[0]);
            result.putString("result","PASS");
            result.putString("detail","SQLite history rendered on Android Canvas; separate segments, no connecting pixels across gap, accessible stale state, unusable, unapproved or detached view clears prior data; empty and unusable are distinct; latest conflict is explicit and not replaced with an older value; result for a different period clears the graph and does not classify new data; source and profile changes also invalidate prior results");
            finish(Activity.RESULT_OK,result);
        }catch(Exception|AssertionError e){
            result.putString("result","FAIL");result.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
