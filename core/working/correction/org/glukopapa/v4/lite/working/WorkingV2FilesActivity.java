package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.provider.DocumentsContract;
import android.system.Os;
import android.system.OsConstants;
import android.content.pm.ApplicationInfo;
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

/** Local review and confirmation of a bounded Android document. Mode-specific hosts supply eligibility. */
public class WorkingV2FilesActivity extends Activity {
    static final String NAME="Glucopapa-v2-trial.gp4w";
    private static final int CREATE=91,OPEN=92,OPEN_V1=93;
    private final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
    private WorkingV2DetailActivity.Journal db;
    private AlertDialog dialog;
    EditText fixtureActivePhrase;
    private byte[] prepared;
    private TextView status;private Button save,pick,pickLegacy;
    private boolean busy,legacyInspecting;
    private volatile boolean alive=true;
    private volatile long visibleGeneration;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!allowedPackage() || !recoveryRuntimeAllowed()){
            finish();return;
        }
        db=new WorkingV2DetailActivity.Journal(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        save=new Button(this);save.setText("Сохранить копию V2");save.setOnClickListener(v->phrase("Защитить копию V2","Подготовить файл",null,this::prepareExport));if(!firstRestoreOnly())box.addView(save);
        pick=new Button(this);pick.setText("Выбрать копию V2");pick.setOnClickListener(v->picker(OPEN));box.addView(pick);
        if(firstRestoreOnly())pick.setFilterTouchesWhenObscured(true);
        if(legacyImportAllowed()){
            pickLegacy=new Button(this);pickLegacy.setText("Выбрать старую копию V1");
            pickLegacy.setFilterTouchesWhenObscured(true);pickLegacy.setOnClickListener(v->picker(OPEN_V1));box.addView(pickLegacy);
        }
        status=new TextView(this);box.addView(status);setContentView(box);box.requestApplyInsets();
        show(firstRestoreOnly()?"Восстановление только в новый пустой профиль.":"Копия журнала V2",false);
    }

    protected boolean allowedPackage(){return WorkingV2DetailActivity.TRIAL.equals(getPackageName());}
    protected boolean recoveryRuntimeAllowed(){return WorkingOwnerState.recoveryFixtureAllowed(this,firstRestoreOnly());}
    protected final void checkFirstRestoreReadiness(java.util.function.Supplier<String> check){
        if(!firstRestoreOnly() || !alive || isFinishing() || status==null)return;
        long token=visibleGeneration;
        show("Проверяю совместимость модулей…",true);
        io.execute(()->{
            String next;
            try{next=check.get();}
            catch(RuntimeException unavailable){next=firstRestoreBlockedMessage();}
            String result=next;
            runOnUiThread(()->{if(token==visibleGeneration)show(result,false);});
        });
    }
    protected boolean legacyImportAllowed(){return true;}
    protected boolean firstRestoreOnly(){return false;}
    protected String firstRestoreBlockedMessage(){return "Нужен новый профиль без выданных разрешений. Журнал не изменён.";}
    protected WorkingOwnerState firstRestoreOwner(){return null;}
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
        busy=pending;status.setText(text);save.setEnabled(!busy);pick.setEnabled(!busy);if(pickLegacy!=null)pickLegacy.setEnabled(!busy);
    }
    private void picker(int request){
        if(firstRestoreOnly()&&(request!=OPEN||!activeOwner())){
            show(firstRestoreBlockedMessage(),false);return;
        }
        boolean write=request==CREATE;
        var mode=write?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT;
        var i=new Intent(mode).addCategory(Intent.CATEGORY_OPENABLE).setType(write?"application/octet-stream":"*/*");
        if(write)i.putExtra(Intent.EXTRA_TITLE,NAME);
        if(firstRestoreOnly())i.putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{show("Выберите файл Android.",true);startActivityForResult(i,request);}
        catch(android.content.ActivityNotFoundException | SecurityException e){clearPrepared();show("Системный выбор файла недоступен.",false);}
    }

    @Override protected void onActivityResult(int request,int result,Intent intent){
        super.onActivityResult(request,result,intent);
        if(request!=CREATE && request!=OPEN && request!=OPEN_V1)return;
        if(firstRestoreOnly()&&request!=OPEN)return;
        Uri uri=intent==null?null:intent.getData();
        if(result!=RESULT_OK || uri==null || !"content".equals(uri.getScheme())){
            clearPrepared();show("Выбор отменён.",false);return;
        }
        if(request==OPEN){
            if(firstRestoreOnly()&&(!activeOwner()||!trustedFreshDocument(uri))){
                show("Копия недоступна для нового профиля. Журнал не изменён.",false);return;
            }
            phrase("Предпросмотр копии V2","Проверить файл",null,key->prepareRestore(uri,key));return;
        }
        if(request==OPEN_V1){
            if(!legacyImportAllowed()){show("В этой сборке доступна только копия V2.",false);return;}
            phrase("Предпросмотр старой копии V1","Проверить файл V1",null,true,key->prepareLegacyRestore(uri,key));
            return;
        }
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
    private boolean trustedFreshDocument(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme()))return false;
        var authority=uri.getAuthority();
        String expected;
        if("com.android.externalstorage.documents".equals(authority))expected="com.android.externalstorage";
        else if("com.android.providers.downloads.documents".equals(authority))expected="com.android.providers.downloads";
        else return false;
        try{
            var provider=getPackageManager().resolveContentProvider(authority,0);
            var app=provider==null?null:provider.applicationInfo;
            return provider!=null&&provider.enabled&&expected.equals(provider.packageName)
                && app!=null&&app.enabled&&expected.equals(app.packageName)
                && (app.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0
                && DocumentsContract.isDocumentUri(this,uri)
                && checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ==android.content.pm.PackageManager.PERMISSION_GRANTED;
        }catch(RuntimeException damaged){return false;}
    }
    private byte[] readFresh(Uri uri)throws IOException {
        if(!trustedFreshDocument(uri))throw new IOException("Trusted local document required");
        var file=getContentResolver().openFileDescriptor(uri,"r");
        if(file==null)throw new IOException("Archive missing");
        byte[] exact=null;
        try(var in=new ParcelFileDescriptor.AutoCloseInputStream(file)){
            var stat=Os.fstat(file.getFileDescriptor());
            if(!OsConstants.S_ISREG(stat.st_mode)||stat.st_size<1||stat.st_size>WorkingBackupEnvelope.MAX_PACKED)
                throw new IOException("Archive size");
            exact=in.readNBytes(Math.toIntExact(stat.st_size)+1);
            var after=Os.fstat(file.getFileDescriptor());
            if(exact.length!=stat.st_size||after.st_size!=stat.st_size||after.st_dev!=stat.st_dev||after.st_ino!=stat.st_ino
                ||after.st_mtim.tv_sec!=stat.st_mtim.tv_sec||after.st_mtim.tv_nsec!=stat.st_mtim.tv_nsec
                ||after.st_ctim.tv_sec!=stat.st_ctim.tv_sec||after.st_ctim.tv_nsec!=stat.st_ctim.tv_nsec)
                throw new IOException("Archive changed during read");
            var bytes=exact;exact=null;return bytes;
        }catch(android.system.ErrnoException error){throw new IOException("Archive descriptor invalid",error);}
        finally{if(exact!=null)Arrays.fill(exact,(byte)0);}
    }
    private byte[] read(Uri uri)throws IOException{
        if(firstRestoreOnly())return readFresh(uri);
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
                    clearPrepared();prepared=exact;picker(CREATE);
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
                var review=firstRestoreOnly()?restore.prepareForFirstOwner(exact,firstRestoreOwner(),key,
                    ()->alive && token==visibleGeneration && activeOwner()):restore.prepare(exact,owner,key);
                runOnUiThread(()->{
                    if(!alive || token!=visibleGeneration){review.close();show("Предпросмотр закрыт.",false);return;}
                    if(firstRestoreOnly()&&!activeOwner()){review.close();show(firstRestoreBlockedMessage(),false);return;}
                    show("Копия V2 проверена. Журнал не изменён.",true);
                    phrase(firstRestoreOnly()?"Восстановление в пустой профиль":"Подтверждение замены V2","Восстановить V2",review,
                        confirmation->apply(restore,review,confirmation));
                });
            }catch(IOException|RuntimeException e){runOnUiThread(()->show("Копия V2 не подтверждена.",false));}
            finally{Arrays.fill(key,'\u0000');if(exact!=null)Arrays.fill(exact,(byte)0);}
        });
    }

    /** A legacy read is selected explicitly. A failed V2 verification never reaches this path. */
    private void prepareLegacyRestore(Uri uri,char[] key) {
        long token=visibleGeneration;
        legacyInspecting=true;
        show("Проверяю старую копию V1…",true);
        io.execute(()->{
            byte[] legacy=null,converted=null;
            WorkingCorrectionRestore.Review owned=null;
            try {
                String owner=profile();if(owner==null)throw new IOException("No active owner");
                legacy=read(uri);
                if(!alive || token!=visibleGeneration)throw new IOException("Legacy review closed");
                var live=db.getWritableDatabase();
                converted=new WorkingCorrectionArchive(this).convertLegacy(live,legacy,owner,key);
                Arrays.fill(legacy,(byte)0);legacy=null;
                var restore=new WorkingCorrectionRestore(this,live,this::profile,SystemClock::elapsedRealtime);
                owned=restore.prepare(converted,owner,key);
                if(owned.incomingCorrections()!=0)throw new IOException("Legacy archive must not contain corrections");
                var review=owned;
                runOnUiThread(()->{
                    if(token==visibleGeneration)legacyInspecting=false;
                    if(!alive || isFinishing() || token!=visibleGeneration || !activeOwner()){
                        review.close();
                        if(alive && !isFinishing() && token==visibleGeneration)show("Предпросмотр V1 закрыт.",false);
                        return;
                    }
                    show("Старая копия V1 проверена. Журнал не изменён.",true);
                    phrase("Подтверждение замены старой копией V1","Восстановить старую копию V1",review,true,
                        confirmation->apply(restore,review,confirmation));
                });
                owned=null; // UI owns the one-use ticket after successful handoff.
            } catch(IOException|RuntimeException e) {
                runOnUiThread(()->{if(alive && token==visibleGeneration){
                    legacyInspecting=false;show("Старая копия V1 не подтверждена.",false);
                }});
            } finally {
                if(owned!=null)owned.close();
                if(legacy!=null)Arrays.fill(legacy,(byte)0);
                if(converted!=null)Arrays.fill(converted,(byte)0);
                Arrays.fill(key,'\u0000');
            }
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
        phrase(title,positive,ticket,false,next);
    }

    private void phrase(String title,String positive,WorkingCorrectionRestore.Review ticket,boolean legacy,Consumer<char[]> next){
        if(!alive){if(ticket!=null)ticket.close();return;}
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        if(ticket!=null){var warning=new TextView(this);warning.setText("Текущих записей: "+ticket.currentFacts()+". В копии записей: "+ticket.incomingFacts()+", поправок: "+ticket.incomingCorrections()+
            (firstRestoreOnly()?". Копия добавится только в новый пустой профиль.":". Текущий журнал заменится. Сначала будет сохранён зашифрованный оригинал."));root.addView(warning);}
        var key=new EditText(this);key.setHint("Фраза копии");key.setContentDescription("Фраза копии");
        key.setSingleLine();key.setSaveEnabled(false);
        key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        key.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        if(!legacy)key.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        root.addView(key);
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
            if(!alive || used[0] || !d.isShowing() || (firstRestoreOnly()&&
                (isFinishing()||d.getWindow()==null||!d.getWindow().getDecorView().hasWindowFocus())))return;
            if(firstRestoreOnly()&&!activeOwner()){
                used[0]=true;
                if(ticket!=null)ticket.close();
                d.dismiss();show(firstRestoreBlockedMessage(),false);return;
            }
            var text=key.getText();if(text.length()<12 || (legacy && text.length()>256)){
                key.setError(legacy?"Введите от 12 до 256 символов.":"Введите не менее 12 символов.");return;
            }
            var secret=new char[text.length()];text.getChars(0,text.length(),secret,0);
            used[0]=true;d.dismiss();next.accept(secret);
        });
    }

    private void clearPrepared(){if(prepared!=null){Arrays.fill(prepared,(byte)0);prepared=null;}}
    @Override protected void onStop(){
        visibleGeneration++;
        if(legacyInspecting){legacyInspecting=false;show("Предпросмотр V1 закрыт.",false);}
        if(dialog!=null)dialog.dismiss();
        super.onStop();
    }
    @Override protected void onDestroy(){
        alive=false;if(dialog!=null)dialog.dismiss();clearPrepared();
        if(db!=null)io.execute(db::close);io.shutdown();super.onDestroy();
    }
}
