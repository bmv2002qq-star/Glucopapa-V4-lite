package org.glukopapa.v4.lite.g0.core;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.*;
import java.util.concurrent.*;

/** Debug fixture only. Private backup, no external import, no production data. */
public final class BackupFixtureActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private TextView status;
    private Button create,inspect,restore;
    private boolean visible,busy;
    private long generation;
    private Selection selected;
    private AlertDialog confirmation;
    private record Selection(FixtureBackup.Stamp saved,long revision,long epoch){}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(24,24,24,24);
        var scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
        var title=new TextView(this);title.setText("Резервная копия — TEST");title.setTextSize(23);root.addView(title);
        var note=new TextView(this);note.setText("Только синтетическая база CORE. Восстановление заменяет содержимое базы, меняет эпоху и блокирует устаревшие операции. Испытательные модули со старой эпохой могут стать недоступны. Не для лечения.");root.addView(note);
        status=new TextView(this);status.setTag("backup-status");root.addView(status);
        create=button(root,"Создать резервную копию","backup-create",()->read(true));
        inspect=button(root,"Проверить сохранённую копию","backup-inspect",()->read(false));
        restore=button(root,"Восстановить выбранную копию","backup-restore",this::confirm);
        update();
    }
    private Button button(LinearLayout root,String text,String tag,Runnable run){
        var b=new Button(this);b.setText(text);b.setTag(tag);b.setOnClickListener(v->run.run());root.addView(b);return b;
    }
    private void update(){
        boolean ready=visible&&!busy&&confirmation==null;
        create.setEnabled(ready);inspect.setEnabled(ready);restore.setEnabled(ready&&selected!=null);
    }
    @Override protected void onStart(){super.onStart();visible=true;selected=null;status.setText("Копия не выбрана");update();}
    @Override protected void onStop(){
        visible=false;generation++;selected=null;busy=false;
        if(confirmation!=null){confirmation.dismiss();confirmation=null;}
        status.setText("");update();super.onStop();
    }
    @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}
    private boolean exists(){return getDatabasePath(TypedFixtureStore.DB).isFile();}
    private void showSelection(Selection sel,String label){
        selected=sel;busy=false;
        status.setText(label+"\nКопия: ревизия "+sel.saved().revision()+", эпоха "+sel.saved().epoch()+"\nТекущая база: ревизия "+sel.revision()+", эпоха "+sel.epoch()+"\nSHA-256: "+sel.saved().sha256());
        update();
    }
    private void failed(long ticket){
        runOnUiThread(()->{if(visible&&ticket==generation&&!isFinishing()){
            selected=null;busy=false;status.setText("Операция не подтверждена. Проверьте состояние базы и копии заново.");update();
        }});
    }
    private void read(boolean make){
        if(!visible||busy||confirmation!=null)return;
        selected=null;busy=true;long ticket=++generation;status.setText("Проверка…");update();
        worker.execute(()->{
            try{
                if(!exists())throw new IllegalStateException("No fixture");
                Selection sel;
                synchronized(RegistryState.class){
                    try(var store=new TypedFixtureStore(this)){
                        var backup=new FixtureBackup(this);
                        var stamp=make?backup.create(store):backup.verify(store);
                        long[] live=TypedFixtureStore.state(store.getReadableDatabase());
                        sel=new Selection(stamp,live[0],live[1]);
                    }
                }
                runOnUiThread(()->{if(visible&&ticket==generation&&!isFinishing())showSelection(sel,make?"Копия создана":"Копия проверена");});
            }catch(Exception e){failed(ticket);}
        });
    }
    private void confirm(){
        if(!visible||busy||confirmation!=null||selected==null)return;
        final Selection sel=selected;
        confirmation=new AlertDialog.Builder(this).setTitle("Восстановить испытательную базу?")
            .setMessage("Копия: ревизия "+sel.saved().revision()+", эпоха "+sel.saved().epoch()+". Текущие данные после этой копии будут заменены.\nSHA-256: "+sel.saved().sha256())
            .setNegativeButton("Отмена",null).setPositiveButton("Восстановить",(d,w)->commit(sel)).create();
        confirmation.setOnDismissListener(d->{confirmation=null;update();});
        confirmation.show();update();
    }
    AlertDialog activeConfirmation(){return confirmation;}
    private void commit(Selection sel){
        if(!visible||busy||selected!=sel)return;
        selected=null;busy=true;long ticket=++generation;status.setText("Восстановление…");update();
        worker.execute(()->{
            try{
                if(!exists())throw new IllegalStateException("No fixture");
                FixtureRestore.Stamp result;
                try(var store=new TypedFixtureStore(this)){
                    result=FixtureRestore.restore(store,new FixtureBackup(this),sel.saved(),sel.revision(),sel.epoch(),FixtureRestore.Fault.NONE);
                }
                runOnUiThread(()->{if(visible&&ticket==generation&&!isFinishing()){
                    busy=false;status.setText("Восстановление подтверждено · Ревизия "+result.revision()+" · Эпоха "+result.epoch());update();
                }});
            }catch(Exception e){failed(ticket);}
        });
    }
}
