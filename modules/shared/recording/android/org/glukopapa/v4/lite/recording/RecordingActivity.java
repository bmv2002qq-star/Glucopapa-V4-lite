package org.glukopapa.v4.lite.recording;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import android.text.InputType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.glukopapa.v4.lite.wire.FactWire;

/** Common synthetic recording form. The only submission is an explicit report of an already completed test event. */
public abstract class RecordingActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    protected LinearLayout form;
    private TextView status;
    private Button record;
    private HistoricalRecording recording;
    private boolean active,busy,pending=true,completed;
    protected abstract String owner();
    protected abstract String title();
    protected abstract void fields();
    protected abstract FactWire.Payload payload();
    protected EditText time;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        recording=new HistoricalRecording(this,owner());
        completed=state!=null&&state.getBoolean("completed",false);
        var scroll=new ScrollView(this);form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(24,24,24,24);scroll.addView(form);
        var header=new TextView(this);header.setText(title()+"\nТолько синтетические данные. Не используется для лечения.");header.setTextSize(21);form.addView(header);
        time=field("Время прошлого события UTC",Instant.now().toString(),false);
        fields();
        record=new Button(this);record.setText("Записать выполненное тестовое событие");record.setEnabled(false);form.addView(record);
        record.setOnClickListener(v->submit());
        var lookup=new Button(this);lookup.setText("Проверить квитанцию");lookup.setOnClickListener(v->recover());form.addView(lookup);
        status=new TextView(this);form.addView(status);setContentView(scroll);
    }
    protected EditText field(String label,String value,boolean numeric){
        var t=new TextView(this);t.setText(label);form.addView(t);
        var e=new EditText(this);e.setContentDescription(label);e.setSingleLine(true);e.setText(value);
        if(numeric)e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        form.addView(e);return e;
    }
    protected static BigDecimal number(EditText input,boolean required){
        String text=input.getText().toString().strip().replace(',','.');
        if(text.isEmpty()&&!required)return null;
        if(!text.matches("[0-9]{1,9}(?:\\.[0-9]{1,6})?"))throw new IllegalArgumentException("Invalid number");
        var n=new BigDecimal(text);
        if(required&&n.signum()<=0)throw new IllegalArgumentException("Positive value required");
        return n;
    }
    @Override protected void onStart(){super.onStart();active=true;recover();}
    @Override protected void onStop(){active=false;super.onStop();}
    @Override protected void onSaveInstanceState(Bundle state){state.putBoolean("completed",completed||busy);super.onSaveInstanceState(state);}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
    private void submit(){
        if(!active||busy||pending||completed)return;
        try{
            Instant event=Instant.parse(time.getText().toString().strip()),now=Instant.now();
            if(event.isAfter(now))throw new IllegalArgumentException("Future time");
            var value=payload();busy=true;record.setEnabled(false);
            status.setText("Сохранение подтверждённого тестового факта…");
            worker.execute(()->{HistoricalRecording.Result r;
                try{r=recording.record(value,event,now);}catch(RuntimeException e){r=new HistoricalRecording.Result("UNKNOWN_OUTCOME",null,true);}
                finishResult(r);
            });
        }catch(RuntimeException e){status.setText("Проверьте заполнение полей. Запись не отправлена.");}
    }
    private void recover(){
        if(!active||busy)return;
        busy=true;record.setEnabled(false);worker.execute(()->finishResult(recording.recover()));
    }
    private void finishResult(HistoricalRecording.Result r){
        runOnUiThread(()->{
            busy=false;pending=r.pending();if("COMMITTED".equals(r.status()))completed=true;
            if(!active||isFinishing())return;
            status.setText(switch(r.status()){
                case "NONE"->"Нет незавершённых операций";
                case "COMMITTED"->"Факт подтверждён CORE: "+r.factId();
                default->"Результат не подтверждён: "+r.status()+". Проверьте квитанцию; не создавайте повторную запись.";
            });
            // After a successful record, do not allow a second tap on the same form.
            record.setEnabled(!pending&&!completed&&"NONE".equals(r.status()));
        });
    }
}
