package org.glukopapa.v4.lite.research;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import android.net.Uri;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Debug only, historical metadata inspector. No model inputs with medical values or numerical results. */
public final class InputInventoryActivity extends Activity{
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private EditText date;private Button read;private TextView status;
    private long generation;private boolean visible,busy;
    private String model(){
        return switch(getPackageName()){
            case "org.glukopapa.v4.lite.g0.m04"->"COB";
            case "org.glukopapa.v4.lite.g0.m05"->"IOB";
            default->throw new SecurityException("Unexpected package");
        };
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(24,24,24,24);
        var scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
        var h=new TextView(this);h.setText(model()+" — испытательный снимок CORE");h.setTextSize(23);root.addView(h);
        var n=new TextView(this);n.setText("Только служебные метаданные TEST. Численный результат недоступен. Не для лечения.");root.addView(n);
        date=new EditText(this);date.setSingleLine(true);date.setHint("Дата UTC: ГГГГ-ММ-ДД");date.setTag("date");root.addView(date);
        var note=new TextView(this);note.setText("Актуальная эпоха считывается из CORE. Старый снимок не используется повторно.");root.addView(note);
        read=new Button(this);read.setText("Проверить снимок");read.setTag("read");root.addView(read);read.setOnClickListener(v->request());
        status=new TextView(this);status.setTag("status");status.setText("Снимок не запрошен");root.addView(status);
    }
    @Override protected void onStart(){super.onStart();visible=true;busy=false;read.setEnabled(true);}
    @Override protected void onStop(){visible=false;generation++;busy=false;status.setText("Снимок не запрошен");super.onStop();}
    @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}
    private void request(){
        if(!visible||busy)return;
        final String start,end;
        try{
            String day=date.getText().toString().strip();var d=LocalDate.parse(day);
            if(!d.toString().equals(day))throw new IllegalArgumentException("Date");
            start=d.atStartOfDay(ZoneOffset.UTC).toInstant().toString();
            end=d.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toString();
            if(Instant.parse(end).isAfter(Instant.now()))throw new IllegalArgumentException("Period");
        }catch(RuntimeException e){status.setText("Некорректный период или эпоха. Запрос не отправлен.");return;}
        long ticket=++generation;busy=true;read.setEnabled(false);status.setText("Чтение CORE…");
        worker.execute(()->{
            String rendered;
            try{
                var extras=new Bundle();extras.putString("start",start);extras.putString("end",end);
                var b=getContentResolver().call(Uri.parse("content://org.glukopapa.v4.lite.g0.core.modelinput"),"inventory-current-v1",null,extras);
                rendered=render(b,model(),-1,start,end);
            }catch(RuntimeException e){rendered="Недоступно: доступ отклонён или CORE недоступен";}
            final String text=rendered;
            runOnUiThread(()->{if(visible&&ticket==generation&&!isFinishing()){busy=false;status.setText(text);read.setEnabled(true);}});
        });
    }
    static String render(Bundle b,String model,long ep,String start,String end){
        if(b==null)return "Недоступно: нет ответа";
        Object state=b.get("status");
        if(!"UNKNOWN".equals(state)){
            if(b.size()!=1||!Set.of("DISABLED","NOT_AVAILABLE","UNKNOWN_OUTCOME","INVALID_INPUT").contains(state))return "Недоступно: неподтверждённый ответ";
            return "Недоступно: "+state;
        }
        if(!b.keySet().equals(Set.of("status","scope","model","profile","epoch","revision","settingsVersion","start","end","reasons","availableCount"))||
           !"TEST".equals(b.get("scope"))||!model.equals(b.get("model"))||!"synthetic-p1".equals(b.get("profile"))||
           !(b.get("epoch") instanceof Long actualEpoch)||actualEpoch<0||actualEpoch>9007199254740991L||(ep>=0&&actualEpoch!=ep)||!start.equals(b.get("start"))||!end.equals(b.get("end"))||
           !(b.get("revision") instanceof Long rev)||rev<0||rev>9007199254740991L||
           !(b.get("settingsVersion") instanceof Long ver)||ver<0||ver>rev||
           !(b.get("availableCount") instanceof Integer count)||count<0||count>1000||
           !(b.get("reasons") instanceof String[] reasons)||reasons.length<3||reasons.length>6)
            return "Недоступно: неподтверждённый ответ";
        var allowed=Set.of("HISTORY_NOT_PROVEN","SETTINGS_NOT_PROVEN","MODEL_NOT_PROVEN","UNKNOWN_NUTRIENT","SETTINGS_ABSENT","FUTURE_CONFIRMED_HEAD");
        var unique=new HashSet<String>();
        for(String reason:reasons)if(reason==null||!allowed.contains(reason)||!unique.add(reason))return "Недоступно: неподтверждённый ответ";
        if(!unique.containsAll(List.of("HISTORY_NOT_PROVEN","MODEL_NOT_PROVEN","SETTINGS_NOT_PROVEN"))||
           (unique.contains("SETTINGS_ABSENT")!=(ver==0))||(unique.contains("FUTURE_CONFIRMED_HEAD")&&count!=0))return "Недоступно: неподтверждённый ответ";
        return "Статус: UNKNOWN\nСнимок на момент чтения (не текущий прогноз)\nРевизия: "+rev+"\nЭпоха: "+actualEpoch+"\nВерсия настроек: "+ver+"\nДоступных записей: "+count+"\nПричины: "+String.join(", ",reasons);
    }
}
