package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.provider.Settings;
import android.view.MotionEvent;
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
    private Button pick,install;
    static final String READ_ONLY="gp4-module-inspection-read-only";
    private boolean allowInstall;
    private WorkModuleArchive.Staged selected;
    private boolean foreground,waiting,askedSystem;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(!new WorkingOwnerState(this).ready()){finish();return;}
        allowInstall=WorkBuildFeatures.INSTALL_UI && !getIntent().getBooleanExtra(READ_ONLY,false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var in=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+in.left,pad+in.top,pad+in.right,pad+in.bottom);return i;
        });
        status=new TextView(this);status.setText("Выберите файл. До отдельного подтверждения модуль не изменится.");box.addView(status);
        pick=new Button(this);pick.setText("Выбрать APK");pick.setFilterTouchesWhenObscured(true);
        pick.setOnClickListener(v->{
            try {
                closeSelected();pick.setEnabled(false);if(install!=null)install.setEnabled(false);
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*"),PICK);
            } catch(android.content.ActivityNotFoundException | SecurityException e){
                show("Системный выбор файла недоступен.");
            }
        });
        box.addView(pick);
        if(WorkBuildFeatures.INSTALL_UI && allowInstall) {
            install=new Button(this);install.setText("Запросить установку Android");install.setEnabled(false);
            install.setFilterTouchesWhenObscured(true);
            install.setOnTouchListener((v,e)->(e.getFlags()&(MotionEvent.FLAG_WINDOW_IS_OBSCURED
                | MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
            install.setOnClickListener(v->installSelected());box.addView(install);
        }
        setContentView(box);box.requestApplyInsets();
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=PICK || status==null || !new WorkingOwnerState(this).ready())return;
        var uri=data==null?null:data.getData();
        if(result!=RESULT_OK || uri==null || !"content".equals(uri.getScheme())){show("Выбор отменён.");return;}
        status.setText("Проверяю файл…");pick.setEnabled(false);
        worker.execute(()->{
            String message;
            WorkModuleArchive.Staged resultFile=null;
            try(var in=getContentResolver().openInputStream(uri)) {
                resultFile=new WorkModuleArchive(this).stage(in);
                var a=resultFile.inspection();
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
            var candidate=resultFile;
            String shown=message;runOnUiThread(()->{
                if(candidate!=null && WorkBuildFeatures.INSTALL_UI && allowInstall && !isDestroyed() && !isFinishing()
                        && candidate.inspection().decision()==WorkModuleUpdatePolicy.Decision.ACCEPT
                        && "m01".equals(candidate.inspection().module())) {
                    closeSelected();selected=candidate;
                } else dispose(candidate);
                show(shown);
            });
        });
    }

    private void show(String message) {
        if(!isDestroyed() && !isFinishing() && status!=null){
            status.setText(message);pick.setEnabled(!waiting && !WorkModuleInstallResult.active(this));
            if(install!=null)install.setEnabled(selected!=null && pick.isEnabled());
        }
    }

    private static void dispose(WorkModuleArchive.Staged item) {
        if(item!=null)try{item.close();}catch(java.io.IOException ignored){}
    }
    private void closeSelected(){dispose(selected);selected=null;}

    @Override protected void onResume() {
        super.onResume();foreground=true;
        if(!WorkBuildFeatures.INSTALL_UI || status==null)return;
        WorkModuleInstallResult.foreground(this);
        if(!waiting)WorkModuleInstallResult.recover(this);
        var last=WorkModuleInstallResult.last(this);
        if(last!=null && !WorkModuleInstallResult.active(this) && selected==null)installStatus(last);
    }
    @Override protected void onPause() {
        foreground=false;WorkModuleInstallResult.detached(this);super.onPause();
    }

    private void installSelected() {
        if(!allowInstall)return;
        if(!foreground || selected==null || waiting || WorkModuleInstallResult.active(this)
                || !new WorkingOwnerState(this).ready())return;
        if(!getPackageManager().canRequestPackageInstalls()) {
            closeSelected();show("Разрешите источник в настройках Android, затем снова выберите файл.");
            try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:"+getPackageName()))); }
            catch(android.content.ActivityNotFoundException | SecurityException ignored) {}
            return;
        }
        var exact=selected;selected=null;waiting=true;askedSystem=false;
        show("Передаю точный проверенный файл установщику Android…");
        worker.execute(()->{
            int id=-1;
            var manager=getPackageManager().getPackageInstaller();
            try(exact) {
                long size=exact.size();
                if(size<=0 || size>WorkModuleArchive.POST_INSTALL_MAX_BYTES) {
                    runOnUiThread(()->installStatus("Размер APK превышает предел точной сверки. Установка не начата."));
                    return;
                }
                String digest=exact.inspection().digest();
                var baseline=WorkModuleArchive.observeInstalled(this,WorkingOwnerState.M01);
                if(digest==null || baseline.status()==WorkModuleArchive.InstalledStatus.UNREADABLE) {
                    runOnUiThread(()->installStatus("Не удалось точно сверить прежний APK. Установка не начата."));
                    return;
                }
                var params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(WorkingOwnerState.M01);
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
                params.setSize(size);
                id=manager.createSession(params);
                try(var session=manager.openSession(id);var out=session.openWrite("base.apk",0,size)) {
                    exact.transfer(out);session.fsync(out);
                }
                int prepared=id;long version=exact.inspection().version();
                runOnUiThread(()->commitPrepared(prepared,version,size,digest,baseline));
            } catch(java.io.IOException | RuntimeException e) {
                if(id>=0)WorkModuleInstallResult.abandon(this,id);
                runOnUiThread(()->installStatus(WorkModuleInstallResult.CANCEL));
            }
        });
    }

    private void commitPrepared(int id,long version,long size,String digest,WorkModuleArchive.Observation baseline) {
        if(!foreground || isFinishing() || isDestroyed() || !getPackageManager().canRequestPackageInstalls()) {
            WorkModuleInstallResult.abandon(this,id);installStatus(WorkModuleInstallResult.CANCEL);return;
        }
        PendingIntent reply=null;
        try(var session=getPackageManager().getPackageInstaller().openSession(id)) {
            reply=WorkModuleInstallResult.arm(this,id,WorkingOwnerState.M01,version,size,digest,baseline);
            session.commit(reply.getIntentSender());
            show("Ожидаю системное подтверждение Android…");
        } catch(java.io.IOException | RuntimeException e) {
            if(reply!=null)reply.cancel();
            WorkModuleInstallResult.abandon(this,id);
            if(reply!=null)WorkModuleInstallResult.commitUncertain(this,id);
            else installStatus(WorkModuleInstallResult.CANCEL);
        }
    }
    boolean requestPlatformConsent(Intent confirmation) {
        if(!foreground || !waiting || askedSystem || isFinishing() || isDestroyed())return false;
        askedSystem=true;
        try {startActivity(confirmation);return true;}
        catch(android.content.ActivityNotFoundException | SecurityException e){return false;}
    }
    void installStatus(String message) {waiting=false;show(message);}

    @Override protected void onDestroy(){closeSelected();worker.shutdown();super.onDestroy();}
}
