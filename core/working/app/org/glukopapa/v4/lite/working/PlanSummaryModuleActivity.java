package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.util.AtomicFile;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.concurrent.Executors;

public final class PlanSummaryModuleActivity extends Activity {
    private static final int OPEN = 17;
    private static final java.util.concurrent.ExecutorService IO = Executors.newSingleThreadExecutor();
    private TextView result;
    private Button picker, rollback;
    private AtomicFile state;
    private PublicKey trust;
    private AlertDialog confirmation;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(24,24,24,24);
        panel.setOnApplyWindowInsetsListener((view,insets)->{
            var b=insets.getInsets(android.view.WindowInsets.Type.systemBars());
            view.setPadding(24+b.left,24+b.top,24+b.right,24+b.bottom);
            return insets;
        });
        TextView title=new TextView(this);
        title.setText("Модули");
        panel.addView(title);
        result=new TextView(this); panel.addView(result);
        var supported=new TextView(this);supported.setText("Сводка плана · подписанный файл модуля");panel.addView(supported);
        picker=new Button(this); picker.setText("Выбрать файл модуля"); panel.addView(picker);
        rollback=new Button(this); rollback.setText("Вернуть проверенную версию"); panel.addView(rollback);
        var scroller=new android.widget.ScrollView(this);
        scroller.setFillViewport(true);
        scroller.addView(panel);
        setContentView(scroller); panel.requestApplyInsets();
        picker.setEnabled(false); rollback.setEnabled(false);
        state=PlanSummaryStore.open(this);
        try {
            trust=PlanSummaryStore.key(this);
        } catch (Exception bad) { result.setText("Импорт недоступен: ключ владельца не настроен."); return; }
        picker.setOnClickListener(v->{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try { startActivityForResult(intent, OPEN); }
            catch (android.content.ActivityNotFoundException unavailable) { refresh("Выбор файла недоступен."); }
        });
        rollback.setOnClickListener(v->transition(s->s.rollback(),"Предыдущая версия восстановлена."));
        refresh("");
    }

    @Override protected void onActivityResult(int request,int status,Intent data) {
        super.onActivityResult(request,status,data);
        if (request!=OPEN || trust==null) return;
        android.util.Log.i("PlanSummary","Document result; accepted="+(status==RESULT_OK));
        if (status!=RESULT_OK || data==null || data.getData()==null) { refresh("Выбор отменён."); return; }
        var uri=data.getData();
        if (!"content".equals(uri.getScheme())) { refresh("Неподдерживаемый источник."); return; }
        picker.setEnabled(false); rollback.setEnabled(false);
        result.setText("Проверяю подпись файла…");
        IO.execute(()->{
            try {
                final Program selected;
                try (InputStream in=getContentResolver().openInputStream(uri)) {
                    if(in==null)throw new IOException("Unavailable document");
                    selected=Program.verify(readBounded(in,PlanSummaryStore.SIZE),trust);
                }
                final PlanSummaryStore.State before=load();
                before.update(selected); // Check version without writing.
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    confirmation=new AlertDialog.Builder(this)
                        .setTitle("Подтвердить обновление")
                        .setMessage("Сводка плана · версия "+selected.version
                            +". Подпись проверена. Обновить модуль?")
                        .setNegativeButton("Отмена",(dialog,which)->refresh("Обновление отменено."))
                        .setPositiveButton("Обновить",(dialog,which)->transition(current->{
                            if(current.floor!=before.floor || !same(current.active,before.active)
                               || !same(current.previous,before.previous))
                                throw new IOException("Module changed while confirmation was open");
                            return current.update(selected);
                        },"Подписанная программа активирована."))
                        .setOnCancelListener(dialog->refresh("Обновление отменено."))
                        .create();
                    confirmation.setOnDismissListener(dialog->confirmation=null);
                    confirmation.show();
                });
            } catch (IOException | SecurityException refused) {
                runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())refresh("Изменение отклонено.");});
            }
        });
    }

    private static boolean same(Program first,Program second) {
        return first==null ? second==null : second!=null && java.util.Arrays.equals(first.signedBytes(), second.signedBytes());
    }

    @Override protected void onDestroy() {
        if(confirmation!=null)confirmation.dismiss();
        super.onDestroy();
    }

    interface Change { PlanSummaryStore.State apply(PlanSummaryStore.State s) throws IOException; }
    private void refresh(String note) { transition(null,note); }
    private void transition(Change f,String note) {
        picker.setEnabled(false); rollback.setEnabled(false);
        IO.execute(()->{
            String message=note;
            try {
                synchronized(PlanSummaryStore.LOCK){if (f!=null) PlanSummaryStore.save(state,trust,f.apply(load()));}
            } catch (IOException | SecurityException refused) { android.util.Log.w("PlanSummary","Module import refused",refused); message="Изменение отклонено."; }
            String heading=message;
            try {
                PlanSummaryStore.State current=load();
                String body=current.active==null?"Модуль не установлен.":
                    "Версия модуля "+current.active.version+" активна";
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    result.setText(heading.isEmpty()?body:heading+"\n"+body);
                    picker.setEnabled(true); rollback.setEnabled(current.previous!=null);
                });
            } catch (IOException | SecurityException unreadable) {
                android.util.Log.w("PlanSummary","Module state unreadable",unreadable);
                runOnUiThread(()->{if(!isDestroyed())result.setText("Состояние не подтверждено. Модуль недоступен.");});
            }
        });
    }

    private PlanSummaryStore.State load() throws IOException {return PlanSummaryStore.load(state,trust);}
    private static byte[] readBounded(InputStream in,int max) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[512];
        for(int n;(n=in.read(buf))!=-1;) {
            if(n==0 || n>max-out.size())throw new IOException("Module exceeds supported size");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
}
