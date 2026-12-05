package org.glukopapa.v4.lite.g0.core;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.*;
import java.time.Instant;
import java.math.BigDecimal;
final class SettingsUiProof {
    static final String P="synthetic-p1";
    static final String TARGET="Тестовый целевой параметр, ммоль/л";
    static final String RATIO="Тестовый параметр, г/ЕД";
    static final String SENS="Тестовый параметр, ммоль/л/ЕД";
    static final String ZONE="Часовой пояс (IANA)";
    static void check(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    static void collect(View v,List<View> out){
        out.add(v);if(v instanceof ViewGroup g)for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),out);
    }
    static List<View> views(Activity a){var result=new ArrayList<View>();collect(a.getWindow().getDecorView(),result);return result;}
    static EditText field(Activity a,String label){
        return views(a).stream().filter(v->v instanceof EditText&&label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription())).map(v->(EditText)v).findFirst().orElseThrow();
    }
    static void set(Instrumentation i,Activity a,String label,String value){i.runOnMainSync(()->field(a,label).setText(value));}
    static void tap(Instrumentation i,Activity a,String label){
        i.runOnMainSync(()->{for(var v:views(a))if(v instanceof Button b&&b.getText().toString().equals(label)){
            if(!b.isEnabled()||!b.performClick())throw new AssertionError("Button unavailable "+label);return;
        }throw new AssertionError("Button missing "+label);});
    }
    static void await(Instrumentation i,Activity a,String text)throws Exception{
        long end=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<end){
            var ok=new java.util.concurrent.atomic.AtomicBoolean();
            i.runOnMainSync(()->ok.set(views(a).stream().anyMatch(v->v instanceof TextView t&&t.getText().toString().contains(text))));
            if(ok.get())return;Thread.sleep(100);
        }throw new IllegalStateException("Missing UI marker "+text);
    }
    static String run(Instrumentation i,Context c)throws Exception{
        c.deleteDatabase(TypedFixtureStore.DB);
        try(var db=new TypedFixtureStore(c)){db.getWritableDatabase();}
        Activity a=i.startActivitySync(new Intent(c,SettingsFixtureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            await(i,a,"Не задано · Версия 0");
            i.runOnMainSync(()->{for(String k:List.of(TARGET,RATIO,SENS))check(field(a,k).getText().length()==0,"Unexpected default");});
            set(i,a,ZONE,"Invalid/Zone");tap(i,a,"Сохранить тестовые настройки");
            await(i,a,"Проверьте формат");
            set(i,a,ZONE,"UTC");set(i,a,TARGET,"1.25");
            tap(i,a,"Сохранить тестовые настройки");await(i,a,"Сохранено в CORE · Версия 1");
            try(var db=new TypedFixtureStore(c)){
                var store=new SettingsFixtureStore(db);var snap=store.snapshot(P,0);
                check(snap.revision()==1&&snap.effective().values().carbsGPerUnit()==null,"Null preserved");
                Instant now=Instant.now();
                check(store.commit(P,0,1,new SettingsFixtureStore.Values("UTC",null,null,null),now,now,SettingsFixtureStore.Fault.NONE).status()==SettingsFixtureStore.Status.COMMITTED,"Concurrent edit");
            }
            set(i,a,TARGET,"2");tap(i,a,"Сохранить тестовые настройки");await(i,a,"Конфликт версии");
            i.runOnMainSync(()->check(field(a,TARGET).getText().length()==0,"Stale field not replaced"));
            set(i,a,SENS,"3");tap(i,a,"Сохранить тестовые настройки");await(i,a,"Сохранено в CORE · Версия 3");
            tap(i,a,"Сохранить тестовые настройки");await(i,a,"Без изменений · Версия 3");
            tap(i,a,"Перечитать настройки");await(i,a,"Прочитано из CORE · Версия 3");
            try(var db=new TypedFixtureStore(c)){
                var snap=new SettingsFixtureStore(db).snapshot(P,0);
                check(snap.revision()==3&&snap.effective().values().targetMmolL()==null&&snap.effective().values().sensitivityMmolLPerUnit().compareTo(new BigDecimal("3"))==0,"Stored UI state");
            }
            return "actual settings UI; no numeric defaults; invalid input; CAS conflict; nulls; no-op; reload";
        }finally{i.runOnMainSync(a::finish);c.deleteDatabase(TypedFixtureStore.DB);}
    }
}
