package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.AndroidDisplayStatus;
import org.glukopapa.v4.lite.source.DisplaySourceStatus;
import org.glukopapa.v4.lite.source.XdripDisplayContract;

/** No glucose values, timestamps, alerts or writes. Checking does not connect a history feed. */
public final class WorkSourceStatusActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new SynchronousQueue<>());
    private static final long RECENT_STATUS_MS=20_000;
    private static final String EXPIRED="Проверка устарела. Проверьте источник снова.";
    private static final String INITIAL="Проверка ещё не выполнена.";
    private boolean visible;
    private CancellationSignal current;
    private Runnable deadline;
    private final Runnable expireRecent=()->expireRecent();
    private TextView result;
    private Button check;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var outer=new ScrollView(this);
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        int padding=Math.round(18*getResources().getDisplayMetrics().density);
        panel.setOnApplyWindowInsetsListener((v,insets)->{
            var bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(padding+bars.left,padding+bars.top,padding+bars.right,padding+bars.bottom);return insets;
        });
        var title=new TextView(this);title.setText("Состояние источника xDrip");title.setTextSize(22);
        panel.addView(title);
        var note=new TextView(this);
        note.setText("Только проверка источника. Значения не показываются, история не ведётся.");
        panel.addView(note);
        check=new Button(this);check.setText("Проверить источник");check.setOnClickListener(v->begin());panel.addView(check);
        result=new TextView(this);result.setText(INITIAL);
        result.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(result);
        outer.addView(panel);setContentView(outer);panel.requestApplyInsets();
    }
    @Override protected void onStart(){super.onStart();visible=true;}
    @Override protected void onStop(){visible=false;main.removeCallbacks(expireRecent);if(current!=null)cancel(current);result.setText(INITIAL);super.onStop();}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}

    private void begin(){
        if(!visible || current!=null)return;
        main.removeCallbacks(expireRecent);
        if(WorkXdripPin.SHA.isEmpty()){
            result.setText("Источник не настроен. Чтение не выполнялось.");return;
        }
        var pin=new XdripDisplayContract.Pin(XdripDisplayContract.DEFAULT_PACKAGE,XdripDisplayContract.AUTHORITY,
            WorkXdripPin.SHA,WorkXdripPin.VERSION);
        var signal=new CancellationSignal();current=signal;check.setEnabled(false);
        result.setText("Проверяю соединение…");
        deadline=()->{if(current==signal){cancel(signal);result.setText("xDrip не ответил вовремя.");}};
        main.postDelayed(deadline,5_000);
        try {
            worker.execute(()->{
                var state=DisplaySourceStatus.State.UNAVAILABLE;
                try{
                    state=AndroidDisplayStatus.check(getApplicationContext(),signal,"local-owner",pin,
                        Clock.systemUTC(),Duration.ofMinutes(10),new CgmIntake(Duration.ZERO)).state();
                }catch(RuntimeException ignored){}
                final var checked=state;
                main.post(()->{
                    if(!visible || current!=signal || isFinishing())return;
                    finish(signal);result.setText(message(checked));
                    if(checked==DisplaySourceStatus.State.RECENT_DISPLAY_ONLY)
                        main.postDelayed(expireRecent,RECENT_STATUS_MS);
                });
            });
        }catch(RejectedExecutionException busy){finish(signal);result.setText("Предыдущий запрос ещё завершается.");}
    }
    private void expireRecent(){if(visible && current==null && !isFinishing())result.setText(EXPIRED);}
    private void finish(CancellationSignal signal){
        if(current!=signal)return;
        current=null;main.removeCallbacks(deadline);deadline=null;check.setEnabled(true);
    }
    private void cancel(CancellationSignal signal){
        finish(signal);
        var task=new Thread(signal::cancel,"xdrip-status-cancel");task.setDaemon(true);task.start();
    }
    private static String message(DisplaySourceStatus.State state){
        return switch(state){
            case NOT_CONFIGURED -> "Источник не настроен. Чтение не выполнялось.";
            case ABSENT -> "Провайдер xDrip не найден.";
            case IDENTITY_REJECTED -> "Версия или подпись xDrip не совпадает. Чтение запрещено.";
            case IDENTITY_CHANGED -> "Источник изменился во время запроса. Ответ отброшен.";
            case READ_DENIED -> "xDrip не разрешил чтение.";
            case UNAVAILABLE -> "Источник недоступен.";
            case NO_SAMPLE -> "xDrip не вернул показание.";
            case INVALID_SAMPLE -> "Ответ xDrip отклонён.";
            case FRESHNESS_UNKNOWN -> "Свежесть ответа не подтверждена.";
            case STALE_DISPLAY_ONLY -> "Показание xDrip устарело. История не проверена.";
            case RECENT_DISPLAY_ONLY -> "xDrip вернул недавнее показание. История не проверена.";
        };
    }
}
