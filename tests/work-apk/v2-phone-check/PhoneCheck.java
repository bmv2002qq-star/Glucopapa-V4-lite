package org.glukopapa.v4.lite.webphonecheck;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.XdripHttpReader;

/** Separate engineering app. No storage, display of values, IPC to CORE, models or background polling. */
public final class PhoneCheck extends Activity {
    private static final String IDLE="Проверка ещё не выполнена.";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new SynchronousQueue<>());
    private TextView result;
    private Button check;
    private long generation;
    private boolean visible;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int gap=Math.round(18*getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((v,w)->{
            var b=w.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(gap+b.left,gap+b.top,gap+b.right,gap+b.bottom);return w;
        });
        var title=new TextView(this);title.setText("Проверка локальной веб-службы xDrip");body.addView(title);
        var note=new TextView(this);note.setText("На этом же телефоне. Приложение не меняет настройки, не показывает и не сохраняет показания.");body.addView(note);
        check=new Button(this);check.setText("Проверить веб-службу");check.setOnClickListener(v->read());body.addView(check);
        result=new TextView(this);result.setSaveEnabled(false);result.setText(IDLE);body.addView(result);
        var scroll=new ScrollView(this);scroll.addView(body);setContentView(scroll);body.requestApplyInsets();
    }
    @Override public void onResume(){super.onResume();visible=true;}
    @Override public void onPause(){visible=false;generation++;result.setText(IDLE);check.setEnabled(true);super.onPause();}
    @Override public void onDestroy(){worker.shutdownNow();super.onDestroy();}
    private void read(){
        if(!visible || !hasWindowFocus() || !check.isEnabled() || isFinishing())return;
        long request=++generation;
        check.setEnabled(false);result.setText("Проверяю…");
        main.postDelayed(()->{
            if(visible&&request==generation){generation++;check.setEnabled(true);result.setText("Веб-служба не ответила вовремя.");}
        },5_000);
        try{
            worker.execute(()->{
                String summary=evaluate();
                main.post(()->{
                    if(!visible || request!=generation || isFinishing() || isDestroyed())return;
                    generation++;check.setEnabled(true);result.setText(hasWindowFocus()?summary:IDLE);
                });
            });
        }catch(RejectedExecutionException busy){generation++;check.setEnabled(true);result.setText("Предыдущая проверка ещё завершается.");}
    }
    private static String evaluate(){
        try{
            var start=Instant.now();
            var rows=XdripHttpReader.readLatestV2("phone-check",start,new CgmIntake(Duration.ofSeconds(5))).readings();
            var end=Instant.now();
            if(rows.isEmpty())return "Веб-служба ответила. Записей нет.";
            var row=rows.get(0);
            var time=row.raw().measured();
            if(end.isBefore(start)||time.isAfter(end)||row.quality()!=CgmIntake.Quality.UNVERIFIED_SOURCE)
                return "Ответ веб-службы отклонён: формат или время.";
            return Duration.between(time,end).compareTo(Duration.ofMinutes(15))<=0
                ? "Локальная веб-служба вернула свежую запись."
                : "Локальная веб-служба вернула старую запись.";
        }catch(java.io.IOException|RuntimeException failure){return "Веб-служба недоступна или ответ отклонён.";}
    }
}
