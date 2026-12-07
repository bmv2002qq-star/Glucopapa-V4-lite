package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.function.Consumer;

/** Uses real Android documents in the isolated V2 trial. Never a component of ordinary WORK. */
public class WorkingV2FilesActivity extends Activity {
    static final String NAME="Glucopapa-v2-trial.gp4w";
    private static final int CREATE=91,OPEN=92;
    private final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
    private WorkingV2DetailActivity.Journal db;
    private AlertDialog dialog;
    EditText fixtureActivePhrase;
    private byte[] prepared;
    private TextView status;private Button save,pick;
    private boolean busy;
    private volatile boolean alive=true;
    private long visibleGeneration;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!allowedPackage() || !"ranchu".equals(android.os.Build.HARDWARE)
            || android.os.Build.VERSION.SDK_INT!=36){finish();return;}
        db=new WorkingV2DetailActivity.Journal(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        save=new Button(this);save.setText("Сохранить копию V2");save.setOnClickListener(v->phrase("Защитить копию V2","Подготовить файл",null,this::prepareExport));box.addView(save);
        pick=new Button(this);pick.setText("Выбрать копию V2");pick.setOnClickListener(v->picker(false));box.addView(pick);
        status=new TextView(this);box.addView(status);setContentView(box);box.requestApplyInsets();
        show("Копия журнала V2",false);
    }

    protected boolean allowedPackage(){return WorkingV2DetailActivity.TRIAL.equals(getPackageName());}
    protected boolean activeOwner(){return true;} // isolated fixture only; integrated trial verifies actual local owner state
    private String profile(){
        if(!alive||!activeOwner())return null;
        String expected=WorkingV2DetailActivity.PROFILE;
        try(var q=db.getReadableDatabase().rawQuery("SELECT profile_id FROM core_profile LIMIT 2",null)){
            return q.moveToFirst() && expected.equals(q.getString(0)) && !q.moveToNext()?expected:null;
        }catch(RuntimeException e){return null;}
    }
    private void show(String text,boolean pending){
        if(!alive || isFinishing() || status==null)return;
        busy=pending;status.setText(text);save.setEnabled(!busy);pick.setEnabled(!busy);
    }
    private void picker(boolean write){
        var mode=write?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT;
        var i=new Intent(mode).addCategory(Intent.CATEGORY_OPENABLE).setType(write?"application/octet-stream":"*/*");
        if(write)i.putExtra(Intent.EXTRA_TITLE,NAME);
        try{show("Выберите файл Android.",true);startActivityForResult(i,write?CREATE:OPEN);}
        catch(android.content.ActivityNotFoundException | SecurityException e){clearPrepared();show("Системный выбор файла недоступен.",false);}
    }

    @Override protected void onActivityResult(int request,int result,Intent intent){
        super.onActivityResult(request,result,intent);
        if(request!=CREATE && request!=OPEN)return;
        Uri uri=intent==null?null:intent.getData();
        if(result!=RESULT_OK || uri==null || !"content".equals(uri.getScheme())){
            clearPrepared();show("Выбор отменён.",false);return;
        }
        if(request==OPEN){phrase("Предпросмотр копии V2","Проверить файл",null,key->prepareRestore(uri,key));return;}
        byte[] expected=prepared;prepared=null;
        if(expected==null){show("Сессия экспорта завершилась.",false);return;}
        io.execute(()->{
            String outcome;
            try{
                try(var o=getContentResolver().openOutputStream(uri,"wt")){
                    if(o==null)throw new IOException("Destination");
                    o.write(expected);o.flush();
                }
                var replay=read(uri);
                try{if(!MessageDigest.isEqual(replay,expected))throw new IOException("Read-back");}
                finally{Arrays.fill(replay,(byte)0);}
                outcome="Копия V2 сохранена и перечитана.";
            }catch(IOException|RuntimeException e){outcome="Не удалось проверить записанный файл.";}
            finally{Arrays.fill(expected,(byte)0);}
            String verified=outcome;runOnUiThread(()->show(verified,false));
        });
    }
    private byte[] read(Uri uri)throws IOException{
        try(var in=getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException("Missing document");
            var b=in.readNBytes(WorkingBackupEnvelope.MAX_PACKED+1);
            if(b.length==0 || b.length>WorkingBackupEnvelope.MAX_PACKED)throw new IOException("Archive size");
            return b;
        }
    }

    private void prepareExport(char[] key){
        show("Шифрую копию…",true);
        long token=visibleGeneration;
        io.execute(()->{
            try{
                var owner=profile();if(owner==null)throw new IOException("No active owner");
                var exact=new WorkingCorrectionArchive(this).create(db.getWritableDatabase(),owner,key);
                runOnUiThread(()->{
                    if(!alive || token!=visibleGeneration){Arrays.fill(exact,(byte)0);show("Экспорт отменён.",false);return;}
                    clearPrepared();prepared=exact;picker(true);
                });
            }catch(IOException|RuntimeException e){runOnUiThread(()->show("Не удалось создать копию.",false));}
            finally{Arrays.fill(key,'\u0000');}
        });
    }

    private void prepareRestore(Uri uri,char[] key){
        long token=visibleGeneration;
        show("Проверяю файл V2…",true);
        io.execute(()->{
            byte[] exact=null;
            try{
                String owner=profile();if(owner==null)throw new IOException("No active owner");
                exact=read(uri);
                var restore=new WorkingCorrectionRestore(this,db.getWritableDatabase(),this::profile,SystemClock::elapsedRealtime);
                var review=restore.prepare(exact,owner,key);
                runOnUiThread(()->{
                    if(!alive || token!=visibleGeneration){review.close();show("Предпросмотр закрыт.",false);return;}
                    show("Копия V2 проверена. Журнал не изменён.",true);
                    phrase("Подтверждение замены V2","Восстановить V2",review,
                        confirmation->apply(restore,review,confirmation));
                });
            }catch(IOException|RuntimeException e){runOnUiThread(()->show("Копия V2 не подтверждена.",false));}
            finally{Arrays.fill(key,'\u0000');if(exact!=null)Arrays.fill(exact,(byte)0);}
        });
    }

    private void apply(WorkingCorrectionRestore restore,WorkingCorrectionRestore.Review review,char[] confirmed){
        show("Сохраняю защищённый оригинал…",true);
        io.execute(()->{
            String result;
            try(review){
                var restored=restore.confirmed(review,confirmed);
                result="Журнал V2 восстановлен. Поправок: "+restored.corrections()+". Оригинал зашифрован.";
            }catch(IOException|RuntimeException e){result="Восстановление V2 не подтверждено.";}
            finally{Arrays.fill(confirmed,'\u0000');}
            String value=result;runOnUiThread(()->show(value,false));
        });
    }

    private void phrase(String title,String positive,WorkingCorrectionRestore.Review ticket,Consumer<char[]> next){
        if(!alive){if(ticket!=null)ticket.close();return;}
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        if(ticket!=null){var warning=new TextView(this);warning.setText("Текущих записей: "+ticket.currentFacts()+". В копии записей: "+ticket.incomingFacts()+", поправок: "+ticket.incomingCorrections()+". Текущий журнал заменится. Сначала будет сохранён зашифрованный оригинал.");root.addView(warning);}
        var key=new EditText(this);key.setHint("Фраза копии");key.setContentDescription("Фраза копии");
        key.setSingleLine();key.setSaveEnabled(false);
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});root.addView(key);
        boolean[] used={false};
        var d=new AlertDialog.Builder(this).setTitle(title).setView(root).setNegativeButton("Отмена",null)
            .setPositiveButton(positive,null).create();
        dialog=d;fixtureActivePhrase=key;
        d.setOnDismissListener(w->{
            key.getText().clear();dialog=null;fixtureActivePhrase=null;
            if(!used[0]){
                if(ticket!=null)ticket.close();
                show(ticket==null?"Действие отменено.":"Восстановление отменено. Журнал не изменён.",false);
            }
        });
        if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
        var go=d.getButton(AlertDialog.BUTTON_POSITIVE);go.setFilterTouchesWhenObscured(true);
        go.setOnTouchListener((v,e)->(e.getFlags()&(MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        go.setOnClickListener(v->{
            if(!alive || used[0] || !d.isShowing())return;
            var text=key.getText();if(text.length()<12){key.setError("Введите не менее 12 символов.");return;}
            var secret=new char[text.length()];text.getChars(0,text.length(),secret,0);
            used[0]=true;d.dismiss();next.accept(secret);
        });
    }

    private void clearPrepared(){if(prepared!=null){Arrays.fill(prepared,(byte)0);prepared=null;}}
    @Override protected void onStop(){visibleGeneration++;if(dialog!=null)dialog.dismiss();super.onStop();}
    @Override protected void onDestroy(){
        alive=false;if(dialog!=null)dialog.dismiss();clearPrepared();
        if(db!=null)io.execute(db::close);io.shutdown();super.onDestroy();
    }
}
