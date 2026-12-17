package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.*;
import java.io.IOException;
import java.util.concurrent.Executors;

/** Read-only display of owner notes. No model, ingestion or fact-writing call. */
public final class CoreHighContextActivity extends Activity {
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout values;
    private long generation;
    private boolean foreground;
    private boolean ready(){return foreground&&!isFinishing()&& !isDestroyed()&&
        WorkLedgerMode.canStart(this)&&new WorkingOwnerState(this).ready();}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=line(body,"Высокий сахар");title.setTextSize(25);title.setAccessibilityHeading(true);
        line(body,"Текущий сахар · CGM");
        line(body,"Нет подтверждённых показаний на этом экране. Тренд неизвестен.");
        var source=new Button(this);source.setText("Открыть состояние CGM");body.addView(source);
        source.setOnClickListener(v->{if(ready())startActivity(new Intent(this,WorkSourceStatusActivity.class));});
        line(body,"Сохранённые настройки владельца");
        values=new LinearLayout(this);values.setOrientation(LinearLayout.VERTICAL);body.addView(values);
        line(body,"Расчёт коррекции и прогноз недоступны. Эти настройки не используются для расчётов.");
        var scroll=new ScrollView(this);scroll.addView(body);setContentView(scroll);body.requestApplyInsets();
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(!ready()){finish();return;}
        values.removeAllViews();
        long ticket=++generation;
        io.execute(()->{
            Object stamp=OwnerContextRestoreFence.capture();
            WorkOwnerParameterNotes.HighContext loaded=null;
            try{if(stamp!=null)loaded=WorkOwnerParameterNotes.readHighContext(this);}
            catch(IOException|RuntimeException ignored){}
            var context=loaded;
            runOnUiThread(()->{
                if(ticket!=generation||!ready())return;
                if(context==null||!OwnerContextRestoreFence.publish(stamp,()->{
                line(values,"Цель владельца: "+(context.ownerTarget().isEmpty()?"не указана":context.ownerTarget()+" ммоль/л"));
                line(values,context.illness());
                line(values,context.activityLevel());
                }))line(values,"Сохранённые настройки недоступны.");
            });
        });
    }
    @Override protected void onStop(){foreground=false;generation++;if(values!=null)values.removeAllViews();super.onStop();}
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private TextView line(LinearLayout parent,String text){var v=new TextView(this);v.setText(text);parent.addView(v);return v;}
}
