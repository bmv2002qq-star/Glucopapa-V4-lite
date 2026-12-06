package org.glukopapa.v4.lite.g0.core;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import android.text.InputType;
import java.time.Instant;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** TEST-only editor. No working profile, default doses, model invocation or treatment advice. */
public final class SettingsFixtureActivity extends Activity {
    private static final String PROFILE="synthetic-p1";
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private EditText zone,target,ratio,sensitivity;
    private TextView status;
    private Button save,reload;
    private long generation,version,epoch;
    private boolean visible,busy,loaded;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        var scroll=new ScrollView(this);var form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);form.setPadding(24,24,24,24);scroll.addView(form);
        var heading=new TextView(this);heading.setText("Настройки CORE — испытательный профиль");heading.setTextSize(23);form.addView(heading);
        var note=new TextView(this);note.setText("Только синтетические значения. Пустое поле означает неизвестно. Настройки не используются для лечения.");form.addView(note);
        zone=field(form,"Часовой пояс (IANA)",false);
        target=field(form,"Тестовый целевой параметр, ммоль/л",true);
        ratio=field(form,"Тестовый параметр, г/ЕД",true);
        sensitivity=field(form,"Тестовый параметр, ммоль/л/ЕД",true);
        status=new TextView(this);form.addView(status);
        save=new Button(this);save.setText("Сохранить тестовые настройки");form.addView(save);save.setOnClickListener(v->commit());
        reload=new Button(this);reload.setText("Перечитать настройки");form.addView(reload);reload.setOnClickListener(v->load());
        updateButtons();setContentView(scroll);
    }
    private EditText field(LinearLayout f,String label,boolean numeric){
        var t=new TextView(this);t.setText(label);f.addView(t);
        var e=new EditText(this);e.setSingleLine(true);e.setContentDescription(label);
        if(numeric)e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        f.addView(e);return e;
    }
    private void updateButtons(){
        boolean edit=visible&&loaded&&!busy;
        for(var e:new EditText[]{zone,target,ratio,sensitivity})if(e!=null)e.setEnabled(edit);
        if(save!=null)save.setEnabled(edit);
        if(reload!=null)reload.setEnabled(visible&&!busy);
    }
    @Override protected void onStart(){super.onStart();visible=true;load();}
    @Override protected void onStop(){visible=false;generation++;loaded=false;busy=false;clearFields();status.setText("");updateButtons();super.onStop();}
    @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}
    private static String decimal(BigDecimal n){return n==null?"":n.toPlainString();}
    private static BigDecimal readNumber(EditText e){
        String raw=e.getText().toString().strip().replace(',','.');
        if(raw.isEmpty())return null;
        if(!raw.matches("[0-9]{1,12}(?:\\.[0-9]{1,12})?"))throw new IllegalArgumentException("Invalid format");
        return new BigDecimal(raw);
    }
    private void clearFields(){for(var e:new EditText[]{zone,target,ratio,sensitivity})e.setText("");}
    private void apply(SettingsFixtureStore.Snapshot snap,String label){
        var current=snap.effective();
        version=current==null?0:current.version();epoch=snap.epoch();clearFields();
        // Timezone is a presentation default only; no numeric settings are inferred.
        zone.setText(current==null?ZoneId.systemDefault().getId():current.values().zone());
        if(current!=null){
            target.setText(decimal(current.values().targetMmolL()));
            ratio.setText(decimal(current.values().carbsGPerUnit()));
            sensitivity.setText(decimal(current.values().sensitivityMmolLPerUnit()));
        }
        loaded=true;busy=false;status.setText(label+" · Версия "+version+" · Ревизия "+snap.revision()+" · Эпоха "+epoch);updateButtons();
    }
    private boolean fixtureExists(){return getDatabasePath(TypedFixtureStore.DB).isFile();}
    private void load(){
        if(!visible||busy)return;
        long ticket=++generation;loaded=false;busy=true;clearFields();status.setText("Чтение настроек…");updateButtons();
        worker.execute(()->{
            try{
                if(!fixtureExists())throw new IllegalStateException("No fixture");
                SettingsFixtureStore.Snapshot snap;
                try(var db=new TypedFixtureStore(this)){snap=new SettingsFixtureStore(db).current(PROFILE);}
                runOnUiThread(()->{if(visible&&ticket==generation&&!isFinishing())apply(snap,snap.effective()==null?"Не задано":"Прочитано из CORE");});
            }catch(Exception e){fail(ticket);}
        });
    }
    private void fail(long ticket){
        runOnUiThread(()->{if(visible&&ticket==generation&&!isFinishing()){
            busy=false;loaded=false;clearFields();status.setText("Состояние недоступно. Перечитайте настройки CORE.");updateButtons();
        }});
    }
    private void commit(){
        if(!visible||busy||!loaded)return;
        final SettingsFixtureStore.Values values;
        try{values=new SettingsFixtureStore.Values(zone.getText().toString().strip(),readNumber(target),readNumber(ratio),readNumber(sensitivity));}
        catch(RuntimeException e){status.setText("Проверьте формат. Изменения не отправлены.");return;}
        long ticket=++generation,expected=version,expectedEpoch=epoch;busy=true;updateButtons();status.setText("Сохранение…");
        worker.execute(()->{
            try{
                if(!fixtureExists())throw new IllegalStateException("No fixture");
                SettingsFixtureStore.Result result;
                Instant now=Instant.now();
                try(var db=new TypedFixtureStore(this)){result=new SettingsFixtureStore(db).commit(PROFILE,expectedEpoch,expected,values,now,now,SettingsFixtureStore.Fault.NONE);}
                runOnUiThread(()->{
                    if(!visible||ticket!=generation||isFinishing())return;
                    if(result.snapshot()==null){fail(ticket);return;}
                    apply(result.snapshot(),switch(result.status()){
                        case COMMITTED->"Сохранено в CORE";
                        case UNCHANGED->"Без изменений";
                        case CONFLICT->"Конфликт версии. Загружена текущая запись; проверьте значения";
                        default->"Недоступно";
                    });
                });
            }catch(Exception e){fail(ticket);}
        });
    }
}
