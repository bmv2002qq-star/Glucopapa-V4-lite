package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Read-only owner preview. No installation permission, intent, or session. */
public final class WorkModuleInspectionActivity extends Activity {
    private static final int PICK=91;
    private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private TextView status;
    private Button pick;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(!WorkBuildFeatures.UPDATE_UI || !new WorkingOwnerState(this).ready()){finish();return;}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var in=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+in.left,pad+in.top,pad+in.right,pad+in.bottom);return i;
        });
        status=new TextView(this);status.setText("Проверка файла не устанавливает модуль.");box.addView(status);
        pick=new Button(this);pick.setText("Выбрать APK");pick.setFilterTouchesWhenObscured(true);
        pick.setOnClickListener(v->{
            try {
                pick.setEnabled(false);
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"),PICK);
            } catch(android.content.ActivityNotFoundException | SecurityException e){
                show("Системный выбор файла недоступен.");
            }
        });
        box.addView(pick);setContentView(box);box.requestApplyInsets();
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=PICK || status==null || !new WorkingOwnerState(this).ready())return;
        var uri=data==null?null:data.getData();
        if(result!=RESULT_OK || uri==null || !"content".equals(uri.getScheme())){show("Выбор отменён.");return;}
        status.setText("Проверяю файл…");pick.setEnabled(false);
        worker.execute(()->{
            String message;
            try(var in=getContentResolver().openInputStream(uri)) {
                var a=new WorkModuleArchive(this).inspect(in);
                message=switch(a.decision()) {
                    case ACCEPT -> "Файл подходит: "+a.module().toUpperCase(java.util.Locale.ROOT)
                        +", версия "+a.version()+". Установка не запущена.";
                    case SIGNER,INSTALLED -> "Не совпадает доверенная подпись модуля.";
                    case VERSION -> "Версия файла не новее установленной.";
                    case ANDROID,CONTRACT -> "Файл несовместим с CORE или Android.";
                    case PACKAGE,MODULE,FORM -> "Файл не является допустимым рабочим модулем.";
                };
            } catch(java.io.IOException | RuntimeException e) {
                message="Не удалось проверить выбранный файл.";
            }
            String shown=message;runOnUiThread(()->show(shown));
        });
    }

    private void show(String message) {
        if(!isDestroyed() && !isFinishing() && status!=null){status.setText(message);pick.setEnabled(true);}
    }

    @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}
}
