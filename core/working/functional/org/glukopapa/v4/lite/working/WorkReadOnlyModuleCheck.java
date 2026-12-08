package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Functional CORE only. Inspects one owner-chosen APK; cannot request installation. */
public final class WorkReadOnlyModuleCheck extends Activity {
    private static final int PICK=81;
    private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private TextView status;
    private Button pick;
    private boolean pending;

    private boolean ownerAllowed(){
        return WorkLedgerMode.functional()&&WorkLedgerMode.canStart(this)&&new WorkingOwnerState(this).ready();
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!ownerAllowed()){finish();return;}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        panel.setOnApplyWindowInsetsListener((v,insets)->{
            var bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return insets;
        });
        status=new TextView(this);status.setText("Проверка APK модуля. Установка здесь недоступна.");
        panel.addView(status);pick=new Button(this);pick.setText("Выбрать APK");
        pick.setFilterTouchesWhenObscured(true);panel.addView(pick);
        pick.setOnClickListener(v->{
            if(pending||!hasWindowFocus()||!ownerAllowed())return;
            pending=true;pick.setEnabled(false);
            try{
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"),PICK);
            }catch(android.content.ActivityNotFoundException|SecurityException unavailable){
                show("Системный выбор файла недоступен.");
            }
        });
        setContentView(panel);panel.requestApplyInsets();
    }
    @Override protected void onActivityResult(int request,int outcome,Intent intent){
        super.onActivityResult(request,outcome,intent);
        if(request!=PICK||!pending||!ownerAllowed()||isFinishing()||isDestroyed())return;
        var uri=intent==null?null:intent.getData();
        if(outcome!=RESULT_OK||uri==null||!"content".equals(uri.getScheme())){show("Выбор отменён.");return;}
        status.setText("Проверяю выбранный файл…");
        worker.execute(()->{
            String result;
            try(var input=getContentResolver().openInputStream(uri)){
                var inspected=new WorkModuleArchive(this).inspect(input);
                result=switch(inspected.decision()){
                    case ACCEPT -> "Файл подходит: "+inspected.module().toUpperCase(java.util.Locale.ROOT)
                        +", версия "+inspected.version()+". Установка не запущена.";
                    case SIGNER,INSTALLED -> "Не совпадает доверенная подпись модуля.";
                    case VERSION -> "Версия файла не новее установленной.";
                    case ANDROID,CONTRACT -> "Файл несовместим с CORE или Android.";
                    case PACKAGE,MODULE,FORM -> "Файл не является допустимым рабочим модулем.";
                };
            }catch(java.io.IOException|RuntimeException invalid){result="Не удалось проверить выбранный файл.";}
            final var display=result;runOnUiThread(()->show(display));
        });
    }
    private void show(String message){
        if(!isFinishing()&&!isDestroyed()&&ownerAllowed()){
            pending=false;status.setText(message);pick.setEnabled(true);
        }
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
