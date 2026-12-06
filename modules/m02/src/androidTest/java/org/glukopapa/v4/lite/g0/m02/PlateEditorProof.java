package org.glukopapa.v4.lite.g0.m02;
import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.wire.FactWire;
final class PlateEditorProof{
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static void collect(View v,List<View> a){a.add(v);if(v instanceof ViewGroup g)for(int j=0;j<g.getChildCount();j++)collect(g.getChildAt(j),a);}
    static List<View> all(Activity a){var v=new ArrayList<View>();collect(a.getWindow().getDecorView(),v);return v;}
    static List<EditText> fields(Activity a,String label){return all(a).stream().filter(v->v instanceof EditText&&label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription())).map(v->(EditText)v).toList();}
    static void click(Activity a,String label,int index){
        var b=all(a).stream().filter(v->v instanceof Button&&label.contentEquals(((Button)v).getText())).map(v->(Button)v).toList().get(index);
        check(b.isEnabled()&&b.performClick(),"Button "+label);
    }
    static String preview(Activity a){return ((TextView)a.getWindow().getDecorView().findViewWithTag("plate-preview")).getText().toString();}
    static String run(Instrumentation i,Context c)throws Exception{
        var a=(RecordActivity)i.startActivitySync(new Intent(c,RecordActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            i.runOnMainSync(()->{
                fields(a,"Фактическая порция").get(0).setText("10");
                fields(a,"Углеводы на 100 г/мл").get(0).setText("2");
                fields(a,"Название тестового продукта").get(0).setText("Строка A");
                click(a,"Добавить тестовый продукт",0);
                fields(a,"Фактическая порция").get(1).setText("20");
                fields(a,"Название тестового продукта").get(1).setText("Строка B");
                click(a,"Рассчитать пищевую ценность",0);
                check(preview(a).contains("Позиции: 2")&&preview(a).contains("0.2 г; неизвестных: 1"),"Unknown subtotal");
                var m=(FactWire.MealData)a.payload();
                check(m.meal().items().size()==2&&m.meal().totals().carbsG()==null,"Unknown total");
                for(var row:m.meal().items())check(row.source().matches("synthetic-[A-Za-z0-9_-]{1,100}"),"CORE source ID contract");
                check(!RecordActivity.manualSourceId("Строка A","Ручной ввод").equals(RecordActivity.manualSourceId("Строка B","Ручной ввод")),"Distinct label references");
                var saved=a.saveDraft();
                var digest=org.glukopapa.v4.lite.contract.FactCodec.mealDigest(m.meal(),java.time.Instant.parse("2026-01-01T00:00:00Z"));
                fields(a,"Название тестового продукта").get(0).setText("Изменённая строка");
                a.restoreDraft(saved);
                check(fields(a,"Название тестового продукта").get(0).getText().toString().equals("Строка A"),"Draft restored");
                check(org.glukopapa.v4.lite.contract.FactCodec.mealDigest(((FactWire.MealData)a.payload()).meal(),java.time.Instant.parse("2026-01-01T00:00:00Z")).equals(digest),"Draft identity preserved");
                check(preview(a).contains("не рассчитаны"),"Restored preview invalidated");
                click(a,"Выше",1);
                check(fields(a,"Название тестового продукта").get(0).getText().toString().equals("Строка B"),"Reorder");
                check(preview(a).contains("не рассчитаны"),"Reorder invalidates preview");
                click(a,"Удалить",0);
                check(fields(a,"Фактическая порция").size()==1,"Remove");
                click(a,"Рассчитать пищевую ценность",0);
                check(preview(a).contains("Углеводы: 0.2 г"),"Known total");
                fields(a,"Фактическая порция").get(0).setText("30");
                check(preview(a).contains("не рассчитаны"),"Edit invalidates preview");
                click(a,"Рассчитать пищевую ценность",0);
                check(preview(a).contains("Углеводы: 0.6 г"),"Recalculated portion");
                check(((FactWire.MealData)a.payload()).meal().totals().carbsG().compareTo(new BigDecimal("0.6"))==0,"Payload rederived");
                a.restoreDraft(new android.os.Bundle());
                boolean denied=false;try{a.payload();}catch(IllegalStateException expected){denied=true;}
                check(denied,"Malformed saved draft denied");
            });
            check(!new org.glukopapa.v4.lite.recording.HistoricalRecording(c,"M02").hasPending(),"No intent from preview");
            return "two editable portions; reorder; remove; unknown totals; preview invalidation; no record";
        }finally{i.runOnMainSync(a::finish);}
    }
}
