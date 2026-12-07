package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowInsets;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.*;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Explicit user-selected SAF destinations; restoration is gated to the validation build. */
public final class WorkBackupActivity extends Activity {
    private static final int SAVE=71, OPEN=72, RESTORE=73, SAVE_ORIGINAL=74;
    private static final String FILE_NAME="Glucopapa-journal.gp4w";
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private TextView status,archiveRange,archiveComparison;
    private Button export,inspect,restore,original;
    private byte[] waitingExport;
    private AlertDialog passwordDialog,restoreDialog;
    private long visibleGeneration;
    private long exportGeneration=-1,previewGeneration=-1;
    private boolean visible;
    private WorkingOwnerState owner;
    private boolean alive() { return !isFinishing() && !isDestroyed(); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner=new WorkingOwnerState(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        var pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=new TextView(this);title.setText("Копия журнала");title.setTextSize(24);box.addView(title);
        var note=new TextView(this);
        note.setText("Копия зашифрована. Проверка файла не восстанавливает и не заменяет текущий журнал.");
        box.addView(note);
        export=button(box,"Сохранить копию журнала",()->requestPassword(true,this::prepareExport));
        inspect=button(box,"Проверить файл копии",()->openPicker(false));
        if(WorkBuildFeatures.RESTORE_UI) {
            restore=button(box,"Подготовить восстановление",()->openPicker(RESTORE));
        }
        original=button(box,"Сохранить версию до восстановления",()->requestPassword(false,this::prepareOriginal));
        status=new TextView(this);box.addView(status);
        archiveRange=new TextView(this);box.addView(archiveRange);
        archiveComparison=new TextView(this);box.addView(archiveComparison);
        setContentView(box);box.requestApplyInsets();
        setState(owner.ready()?"Выберите действие.":"Сначала создайте локальный профиль.",false);
    }

    private Button button(LinearLayout box,String title,Runnable run) {
        var b=new Button(this);b.setText(title);b.setOnClickListener(v->run.run());box.addView(b);return b;
    }
    private void setState(String msg,boolean busy) {
        if(!alive())return;
        status.setText(msg);
        export.setEnabled(owner.ready() && !busy);
        inspect.setEnabled(owner.ready() && !busy);
        if(restore!=null)restore.setEnabled(owner.ready() && !busy);
        boolean existing=owner.ready() && WorkingLedgerRestore.hasProtectedOriginal(this);
        original.setVisibility(existing?android.view.View.VISIBLE:android.view.View.GONE);
        original.setEnabled(existing && !busy);
    }
    private void openPicker(boolean save) { openPicker(save?SAVE:OPEN); }
    private void openPicker(int request) {
        boolean save=request==SAVE || request==SAVE_ORIGINAL;
        if(!alive() || !owner.ready()) { wipePrepared();return; }
        clearArchiveDetails();
        var intent=new Intent(save?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(save?"application/octet-stream":"*/*");
        if(save)intent.putExtra(Intent.EXTRA_TITLE,request==SAVE_ORIGINAL?"Glucopapa-before-restore.gp4w":FILE_NAME);
        try {
            setState(save?"Выберите, куда сохранить копию.":"Выберите зашифрованную копию.",true);
            startActivityForResult(intent,request);
        } catch(ActivityNotFoundException | SecurityException e) {
            wipePrepared();setState("Системный выбор файла недоступен.",false);
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=SAVE && request!=OPEN && request!=SAVE_ORIGINAL && !(WorkBuildFeatures.RESTORE_UI && request==RESTORE)) return;
        if(result!=RESULT_OK || data==null || data.getData()==null || !"content".equals(data.getData().getScheme())) {
            wipePrepared();setState("Выбор файла отменён.",false);return;
        }
        Uri uri=data.getData();
        if(request==SAVE || request==SAVE_ORIGINAL) {
            byte[] snapshot=waitingExport;waitingExport=null;
            if(snapshot==null) { setState("Сессия сохранения завершилась. Создайте копию повторно.",false);return; }
            writeDocument(uri,snapshot,request==SAVE_ORIGINAL);
        } else if(request==RESTORE) {
            setState("Введите фразу для предпросмотра. Замены пока не будет.",false);
            requestPassword(false,key->prepareRestore(uri,key));
        } else {
            setState("Введите фразу для проверки выбранной копии.",false);
            requestPassword(false,key->previewDocument(uri,key));
        }
    }
    private void prepareExport(char[] key) { prepareDocumentCopy(key,false); }
    private void prepareOriginal(char[] key) { prepareDocumentCopy(key,true); }

    private void prepareDocumentCopy(char[] key,boolean originalCopy) {
        if(!visible || !alive() || !owner.ready() || exportGeneration!=-1) {
            Arrays.fill(key,'\u0000');return;
        }
        var generation=visibleGeneration;
        exportGeneration=generation;
        setState(originalCopy?"Проверяю защищённый оригинал…":"Подготавливаю зашифрованную копию…",true);
        io.execute(()->{
            byte[] snapshot=null;
            try(var ledger=new CoreFactLedger(this)) {
                snapshot=originalCopy
                    ? new WorkingLedgerRestore(this,ledger).verifiedOriginal(WorkingOwnerState.PROFILE,key)
                    : new WorkingLedgerBackup(this,ledger).create(WorkingOwnerState.PROFILE,key);
            } catch(IOException | RuntimeException e) {
                if(snapshot!=null)Arrays.fill(snapshot,(byte)0);
                snapshot=null;
            } finally { Arrays.fill(key,'\u0000'); }
            var packed=snapshot;
            runOnUiThread(()->{
                if(exportGeneration!=generation || visibleGeneration!=generation || !visible || !alive()) {
                    if(packed!=null)Arrays.fill(packed,(byte)0);
                    return;
                }
                exportGeneration=-1;
                if(!owner.ready() || packed==null) {
                    if(packed!=null)Arrays.fill(packed,(byte)0);
                    setState(originalCopy?"Оригинал не подтверждён. Проверьте фразу или наличие сохранённой версии."
                        :"Не удалось подготовить копию. Текущий журнал не изменён.",false);
                    return;
                }
                wipePrepared();waitingExport=packed;
                openPicker(originalCopy?SAVE_ORIGINAL:SAVE);
            });
        });
    }
    private void writeDocument(Uri uri,byte[] snapshot,boolean original) {
        setState("Записываю и проверяю файл…",true);
        io.execute(()->{
            String result;
            try {
                try(var out=getContentResolver().openOutputStream(uri,"wt")) {
                    if(out==null)throw new IOException("Write unavailable");
                    out.write(snapshot);out.flush();
                }
                byte[] confirm=read(uri);
                try {
                    if(!MessageDigest.isEqual(snapshot,confirm)) throw new IOException("Written file differs");
                } finally { Arrays.fill(confirm,(byte)0); }
                result=original?"Оригинал сохранён и проверен повторным чтением.":"Копия сохранена и проверена повторным чтением.";
            } catch(IOException | RuntimeException e) {
                result="Не удалось проверить сохранение. Не используйте выбранный файл как резервную копию.";
            } finally { Arrays.fill(snapshot,(byte)0); }
            String note=result;runOnUiThread(()->setState(note,false));
        });
    }
    private byte[] read(Uri uri) throws IOException {
        try(var in=getContentResolver().openInputStream(uri)) {
            if(in==null)throw new IOException("Read unavailable");
            return WorkingBackupEnvelope.readPacked(in);
        }
    }
    private void previewDocument(Uri uri,char[] key) {
        if(!visible || !alive() || previewGeneration!=-1){Arrays.fill(key,'\u0000');return;}
        final long generation=visibleGeneration;
        previewGeneration=generation;clearArchiveDetails();
        setState("Проверяю копию без восстановления…",true);
        io.execute(()->{
            byte[] data=null;String msg;String range="",comparison="";
            try(var ledger=new CoreFactLedger(this)) {
                data=read(uri);
                var checked=new WorkingLedgerBackup(this,ledger).compare(data,WorkingOwnerState.PROFILE,key);
                var p=checked.preview();
                msg="Копия проверена. Еда: "+p.meals()+". Инъекции: "+p.injections()+". Текущий журнал не изменён.";
                range=period(p);
                var before=checked.comparison();
                comparison=before==null?"Сравнение с текущим журналом недоступно.":
                    "На момент проверки: совпадают "+before.same()+", только в копии "+before.onlyInArchive()
                    +", только в журнале "+before.onlyInJournal()+", различаются "+before.different()+".";
            } catch(IOException | RuntimeException e) {
                msg="Копия не подтверждена. Проверьте файл и фразу. Текущий журнал не изменён.";
            } finally {
                Arrays.fill(key,'\u0000');if(data!=null)Arrays.fill(data,(byte)0);
            }
            String note=msg,dates=range,delta=comparison;
            runOnUiThread(()->{
                if(previewGeneration!=generation || visibleGeneration!=generation || !visible || !alive())return;
                previewGeneration=-1;setState(note,false);archiveRange.setText(dates);archiveComparison.setText(delta);
            });
        });
    }
    private void clearArchiveDetails(){archiveRange.setText("");archiveComparison.setText("");}
    private static String period(WorkingLedgerBackup.Preview archive){
        if(archive.oldest()==null || archive.latest()==null)return "В копии нет записей.";
        var fmt=java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.systemDefault());
        return "Период записей в копии: "+fmt.format(archive.oldest())+" – "+fmt.format(archive.latest())+".";
    }
    private void prepareRestore(Uri uri,char[] key) {
        setState("Сравниваю копию и текущую версию журнала…",true);
        long generation=visibleGeneration;
        io.execute(()->{
            byte[] packed=null;
            CoreFactLedger ledger=null;
            try {
                packed=read(uri);
                ledger=new CoreFactLedger(this);
                var operation=new WorkingLedgerRestore(this,ledger);
                var session=new RestoreSession(ledger,operation,operation.prepare(packed,WorkingOwnerState.PROFILE,key));
                ledger=null;
                runOnUiThread(()->{
                    if(!alive() || visibleGeneration!=generation || !owner.ready()) {
                        session.close();
                        setState("Предпросмотр закрыт. Журнал не изменён.",false);return;
                    }
                    showRestore(session,generation);
                });
            } catch(IOException | RuntimeException e) {
                runOnUiThread(()->setState("Восстановление не подготовлено. Журнал не изменён.",false));
            } finally {
                if(ledger!=null)ledger.close();
                Arrays.fill(key,'\u0000');
                if(packed!=null)Arrays.fill(packed,(byte)0);
            }
        });
    }

    private record RestoreSession(CoreFactLedger ledger, WorkingLedgerRestore operation,
                                  WorkingLedgerRestore.Review review) implements AutoCloseable {
        @Override public void close() { review.close();ledger.close(); }
    }

    private void showRestore(RestoreSession session,long generation) {
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var current=session.review().current();var source=session.review().source();
        var warning=new TextView(this);
        warning.setText("Текущий журнал: "+current.revision()+" записей. В копии: "+source.revision()
            +" записей (еда: "+source.meals()+", инъекции: "+source.injections()+"). "
            +"После замены текущие записи исчезнут из журнала. Перед заменой приложение сохранит "
            +"зашифрованный оригинал внутри CORE под той же фразой.");
        box.addView(warning);
        var range=new TextView(this);range.setText(period(source));box.addView(range);
        var delta=session.review().difference();
        var impact=new TextView(this);
        impact.setText(delta==null?"Точные различия не удалось определить.":
            "При замене: только в текущем журнале "+delta.onlyInJournal()+", только в копии "+delta.onlyInArchive()
            +", совпадают "+delta.same()+", различаются "+delta.different()+".");
        box.addView(impact);
        var key=password(box,"Фраза для восстановления");
        var hint=new TextView(this);box.addView(hint);
        var dlg=new AlertDialog.Builder(this).setTitle("Подтвердить замену журнала").setView(box)
            .setNegativeButton("Отмена",null).setPositiveButton("Заменить журнал",null).create();
        restoreDialog=dlg;
        var handedOff=new java.util.concurrent.atomic.AtomicBoolean();
        dlg.setOnDismissListener(d->{
            key.getText().clear();
            restoreDialog=null;
            if(!handedOff.get()) {
                session.close();
                setState("Восстановление отменено. Журнал не изменён.",false);
            }
        });
        if(dlg.getWindow()!=null)dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dlg.show();
        var action=dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        action.setFilterTouchesWhenObscured(true);
        action.setOnTouchListener((v,e)->(e.getFlags()&(MotionEvent.FLAG_WINDOW_IS_OBSCURED
            | MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        action.setOnClickListener(v->{
            if(!alive() || generation!=visibleGeneration || !owner.ready() || !dlg.isShowing())return;
            if(!acceptedLength(key)) {
                hint.setText("Введите фразу копии (от 12 до 256 символов).");return;
            }
            char[] phrase=chars(key);
            if(!handedOff.compareAndSet(false,true)) {Arrays.fill(phrase,'\u0000');return;}
            dlg.dismiss();
            setState("Проверяю версию и сохраняю оригинал перед заменой…",true);
            io.execute(()->{
                String outcome;
                try(session) {
                    var applied=session.operation().confirm(session.review(),phrase);
                    outcome="Копия восстановлена. Записей: "+applied.restoredRevision()+". Оригинал сохранён зашифрованным.";
                } catch(IOException | RuntimeException e) {
                    outcome="Замена не подтверждена. Проверьте фразу и начните с нового предпросмотра.";
                } finally { Arrays.fill(phrase,'\u0000'); }
                String shown=outcome;runOnUiThread(()->setState(shown,false));
            });
        });
    }

    private void requestPassword(boolean twice,Consumer<char[]> accept) {
        if(!alive() || !owner.ready() || (passwordDialog!=null && passwordDialog.isShowing()))return;
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var field=password(box,"Фраза копии");
        var repeat=twice?password(box,"Повтор фразы"):null;
        var hint=new TextView(this);hint.setText("От 12 до 256 символов. Фраза не сохраняется.");box.addView(hint);
        final long generation=visibleGeneration;
        var submitted=new java.util.concurrent.atomic.AtomicBoolean();
        var dlg=new AlertDialog.Builder(this).setTitle(twice?"Защитить копию":"Проверить копию")
            .setView(box).setNegativeButton("Отмена",null)
            .setPositiveButton(twice?"Подготовить копию":"Проверить",null)
            .setOnDismissListener(d->{
                field.getText().clear();if(repeat!=null)repeat.getText().clear();
                if(passwordDialog==d)passwordDialog=null;
                if(!submitted.get() && visible && visibleGeneration==generation && alive()) {
                    clearArchiveDetails();
                    setState("Ввод фразы отменён. Журнал не изменён.",false);
                }
            }).create();
        passwordDialog=dlg;
        if(dlg.getWindow()!=null)dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dlg.show();
        var primary=dlg.getButton(AlertDialog.BUTTON_POSITIVE);primary.setFilterTouchesWhenObscured(true);
        primary.setOnClickListener(v->{
            if(!acceptedLength(field) || (repeat!=null && !acceptedLength(repeat))) {
                hint.setText("Фраза должна содержать от 12 до 256 символов. Ввод не обрезан.");return;
            }
            char[] a=chars(field),b=repeat==null?null:chars(repeat);
            boolean match=b==null || Arrays.equals(a,b);
            if(b!=null)Arrays.fill(b,'\u0000');
            if(!match) {
                Arrays.fill(a,'\u0000');hint.setText("Фразы не совпадают.");return;
            }
            if(passwordDialog!=dlg || !visible || visibleGeneration!=generation || !alive()
                    || !submitted.compareAndSet(false,true)) {
                Arrays.fill(a,'\u0000');return;
            }
            dlg.dismiss();accept.accept(a);
        });
    }
    private static EditText password(LinearLayout box,String label) {
        var v=new EditText(box.getContext());v.setHint(label);v.setContentDescription(label);
        v.setSingleLine();v.setSaveEnabled(false);
        v.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        v.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        // A LengthFilter would silently change the encryption key, especially on paste.
        box.addView(v);return v;
    }
    private static boolean acceptedLength(EditText field) {
        int length=field.getText().length();
        return length>=12 && length<=256;
    }
    private static char[] chars(EditText field) {
        var content=field.getText();var bytes=new char[content.length()];content.getChars(0,content.length(),bytes,0);return bytes;
    }
    private void wipePrepared() { if(waitingExport!=null){Arrays.fill(waitingExport,(byte)0);waitingExport=null;} }
    @Override protected void onStart() {
        super.onStart();visible=true;
    }
    @Override protected void onStop() {
        visible=false;
        ++visibleGeneration;
        clearArchiveDetails();
        if(previewGeneration!=-1){
            previewGeneration=-1;
            setState("Проверка копии прекращена при выходе с экрана.",false);
        }
        if(exportGeneration!=-1) {
            exportGeneration=-1;wipePrepared();
            setState("Подготовка копии прекращена при выходе с экрана. Файл не записан.",false);
        }
        if(passwordDialog!=null && passwordDialog.isShowing())passwordDialog.dismiss();
        if(restoreDialog!=null && restoreDialog.isShowing())restoreDialog.dismiss();
        super.onStop();
    }
    @Override protected void onDestroy() {
        if(passwordDialog!=null)passwordDialog.dismiss();
        wipePrepared();io.shutdown();super.onDestroy();
    }
}
