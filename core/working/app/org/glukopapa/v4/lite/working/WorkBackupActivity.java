package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Explicit user-selected SAF destinations. This screen cannot replace or restore the ledger. */
public final class WorkBackupActivity extends Activity {
    private static final int SAVE=71, OPEN=72;
    private static final String FILE_NAME="Glucopapa-journal.gp4w";
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private TextView status;
    private Button export,inspect;
    private byte[] waitingExport;
    private AlertDialog passwordDialog;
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
        status=new TextView(this);box.addView(status);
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
    }
    private void openPicker(boolean save) {
        if(!alive() || !owner.ready()) { wipePrepared();return; }
        var intent=new Intent(save?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(save?"application/octet-stream":"*/*");
        if(save)intent.putExtra(Intent.EXTRA_TITLE,FILE_NAME);
        try {
            setState(save?"Выберите, куда сохранить копию.":"Выберите зашифрованную копию.",true);
            startActivityForResult(intent,save?SAVE:OPEN);
        } catch(ActivityNotFoundException | SecurityException e) {
            wipePrepared();setState("Системный выбор файла недоступен.",false);
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=SAVE && request!=OPEN) return;
        if(result!=RESULT_OK || data==null || data.getData()==null || !"content".equals(data.getData().getScheme())) {
            wipePrepared();setState("Выбор файла отменён.",false);return;
        }
        Uri uri=data.getData();
        if(request==SAVE) {
            byte[] snapshot=waitingExport;waitingExport=null;
            if(snapshot==null) { setState("Сессия сохранения завершилась. Создайте копию повторно.",false);return; }
            writeDocument(uri,snapshot);
        } else {
            setState("Введите фразу для проверки выбранной копии.",false);
            requestPassword(false,key->previewDocument(uri,key));
        }
    }
    private void prepareExport(char[] key) {
        setState("Подготавливаю зашифрованную копию…",true);
        io.execute(()->{
            byte[] snapshot;
            try(var ledger=new CoreFactLedger(this)) {
                snapshot=new WorkingLedgerBackup(this,ledger).create(WorkingOwnerState.PROFILE,key);
            } catch(IOException | RuntimeException e) {
                runOnUiThread(()->setState("Не удалось подготовить копию. Текущий журнал не изменён.",false));return;
            } finally { Arrays.fill(key,'\u0000'); }
            runOnUiThread(()->{
                if(!alive()){Arrays.fill(snapshot,(byte)0);return;}
                wipePrepared();waitingExport=snapshot;openPicker(true);
            });
        });
    }
    private void writeDocument(Uri uri,byte[] snapshot) {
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
                result="Копия сохранена и проверена повторным чтением.";
            } catch(IOException | RuntimeException e) {
                result="Не удалось проверить сохранение. Не используйте выбранный файл как резервную копию.";
            } finally { Arrays.fill(snapshot,(byte)0); }
            String note=result;runOnUiThread(()->setState(note,false));
        });
    }
    private byte[] read(Uri uri) throws IOException {
        try(var in=getContentResolver().openInputStream(uri)) {
            if(in==null)throw new IOException("Read unavailable");
            byte[] b=in.readNBytes(WorkingBackupEnvelope.MAX_PACKED+1);
            if(b.length==0 || b.length>WorkingBackupEnvelope.MAX_PACKED)throw new IOException("File size");
            return b;
        }
    }
    private void previewDocument(Uri uri,char[] key) {
        setState("Проверяю копию без восстановления…",true);
        io.execute(()->{
            byte[] data=null;String msg;
            try(var ledger=new CoreFactLedger(this)) {
                data=read(uri);
                var p=new WorkingLedgerBackup(this,ledger).preview(data,WorkingOwnerState.PROFILE,key);
                msg="Копия проверена. Еда: "+p.meals()+". Инъекции: "+p.injections()+". Текущий журнал не изменён.";
            } catch(IOException | RuntimeException e) {
                msg="Копия не подтверждена. Проверьте файл и фразу. Текущий журнал не изменён.";
            } finally {
                Arrays.fill(key,'\u0000');if(data!=null)Arrays.fill(data,(byte)0);
            }
            String note=msg;runOnUiThread(()->setState(note,false));
        });
    }
    private void requestPassword(boolean twice,Consumer<char[]> accept) {
        if(!alive() || !owner.ready() || (passwordDialog!=null && passwordDialog.isShowing()))return;
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var field=password(box,"Фраза копии");
        var repeat=twice?password(box,"Повтор фразы"):null;
        var hint=new TextView(this);hint.setText("Не менее 12 символов. Фраза не сохраняется.");box.addView(hint);
        var dlg=new AlertDialog.Builder(this).setTitle(twice?"Защитить копию":"Проверить копию")
            .setView(box).setNegativeButton("Отмена",null)
            .setPositiveButton(twice?"Подготовить копию":"Проверить",null)
            .setOnDismissListener(d->{field.getText().clear();if(repeat!=null)repeat.getText().clear();}).create();
        passwordDialog=dlg;
        if(dlg.getWindow()!=null)dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dlg.show();
        var primary=dlg.getButton(AlertDialog.BUTTON_POSITIVE);primary.setFilterTouchesWhenObscured(true);
        primary.setOnClickListener(v->{
            char[] a=chars(field),b=repeat==null?null:chars(repeat);
            boolean match=b==null || Arrays.equals(a,b);
            if(b!=null)Arrays.fill(b,'\u0000');
            if(!match || a.length<12 || a.length>256) {
                Arrays.fill(a,'\u0000');hint.setText("Нужны совпадающие фразы длиной от 12 до 256 символов.");return;
            }
            dlg.dismiss();accept.accept(a);
        });
    }
    private static EditText password(LinearLayout box,String label) {
        var v=new EditText(box.getContext());v.setHint(label);v.setContentDescription(label);
        v.setSingleLine();v.setSaveEnabled(false);
        v.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        v.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        v.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});box.addView(v);return v;
    }
    private static char[] chars(EditText field) {
        var content=field.getText();var bytes=new char[content.length()];content.getChars(0,content.length(),bytes,0);return bytes;
    }
    private void wipePrepared() { if(waitingExport!=null){Arrays.fill(waitingExport,(byte)0);waitingExport=null;} }
    @Override protected void onDestroy() {
        if(passwordDialog!=null)passwordDialog.dismiss();
        wipePrepared();io.shutdown();super.onDestroy();
    }
}
