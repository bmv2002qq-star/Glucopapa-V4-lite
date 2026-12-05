package org.glukopapa.v4.lite.g0.core;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import org.glukopapa.v4.lite.contract.Probe;

public final class MainActivity extends Activity {
    private static final int PICK = 42;
    private static final java.util.concurrent.atomic.AtomicBoolean staging=new java.util.concurrent.atomic.AtomicBoolean();
    private static final long MAX_APK = 32L * 1024 * 1024;
    private TextView status;
    private LinearLayout inventory;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);
        status = new TextView(this);
        root.addView(status);
        var dashboard=new android.content.ComponentName(this,getPackageName()+".CgmDashboardActivity");
        try{
            getPackageManager().getActivityInfo(dashboard,0);
            button(root,"График CGM",()->startActivity(new Intent().setComponent(dashboard)));
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        var settings=new android.content.ComponentName(this,getPackageName()+".SettingsFixtureActivity");
        try{
            getPackageManager().getActivityInfo(settings,0);
            button(root,"Настройки испытательного профиля",()->startActivity(new Intent().setComponent(settings)));
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        var backup=new android.content.ComponentName(this,getPackageName()+".BackupFixtureActivity");
        try{
            getPackageManager().getActivityInfo(backup,0);
            button(root,"Резервная копия испытательной базы",()->startActivity(new Intent().setComponent(backup)));
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        button(root, "Открыть М01", () -> {
            if (!enabled()) { show("Модуль отключён"); return; }
            if(ModuleInventory.read(this).get(0).status()!=ModuleInventory.Status.INSTALLED){show("Модуль отсутствует или не прошёл проверку");return;}
            Intent intent = getPackageManager().getLaunchIntentForPackage(Probe.M01);
            if (intent == null) show("М01 не установлен"); else startActivity(intent);
        });
        button(root, "Включить / отключить М01", () -> {
            RegistryState.setEnabled(this,!enabled());
            refresh();
        });
        button(root,"Установить / обновить М01 из APK",()->pickModule(0));
        inventory=new LinearLayout(this);inventory.setOrientation(LinearLayout.VERTICAL);root.addView(inventory);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.addView(root);
        setContentView(scroll);
        refresh();
    }
    private void pickModule(int index){
        if(index<0||index>=ModuleInventory.SPECS.size()||staging.get()){show("Другая установка уже подготавливается");return;}
        if(!getPackageManager().canRequestPackageInstalls()){
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
            show("Разрешите установку из этого источника, затем повторите выбор файла");return;
        }
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("application/vnd.android.package-archive");intent.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent,PICK+index);
    }
    private void button(LinearLayout root, String label, Runnable action) {
        Button button = new Button(this); button.setText(label);
        button.setOnClickListener(v -> action.run()); root.addView(button);
    }
    private boolean enabled() { return RegistryState.enabled(this); }
    private void show(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private void refresh() {
        if (status == null) return;
        if(inventory!=null){
            inventory.removeAllViews();
            var heading=new TextView(this);heading.setText("Установленные модули");heading.setTextSize(22);inventory.addView(heading);
            for(var e:ModuleInventory.read(this)){
                var line=new TextView(this);line.setPadding(0,12,0,4);
                line.setText(e.spec().id()+" · "+e.spec().title()+"\n"+ModuleInventory.label(e));inventory.addView(line);
                int index=ModuleInventory.SPECS.indexOf(e.spec());
                if(index>0)button(inventory,"Установить / обновить "+e.spec().id()+" из APK",()->pickModule(index));
                if(e.status()==ModuleInventory.Status.INSTALLED&&!e.spec().id().equals("M01")){
                    var warning=new TextView(this);warning.setText(index>=3?"Исследовательский каркас: численный результат недоступен":"Испытательный модуль; рабочий доступ не подтверждён");inventory.addView(warning);
                    button(inventory,"Открыть "+e.spec().id(),()->{
                        var current=ModuleInventory.read(this).stream().filter(x->x.spec().equals(e.spec())).findFirst().orElseThrow();
                        if(current.status()!=ModuleInventory.Status.INSTALLED){show("Модуль недоступен");refresh();return;}
                        var intent=getPackageManager().getLaunchIntentForPackage(e.spec().pkg());
                        if(intent==null)show("Экран модуля недоступен");else startActivity(intent);
                    });
                }
            }
        }
        String version = "не установлен";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(Probe.M01, 0);
            version = info.versionName + " (" + info.getLongVersionCode() + ")";
        } catch (Exception ignored) {}
        try (MarkerDb db = new MarkerDb(this)) {
            status.setText("G0: только тестовый маркер\nCORE: " + db.marker() + "\nМ01: " + version + "\n" + (enabled() ? "Включён" : "Отключён"));
        }
    }
    @Override protected void onResume() { super.onResume(); refresh(); }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        int index=request-PICK;
        if(index<0||index>=ModuleInventory.SPECS.size()||result!=RESULT_OK||data==null||data.getData()==null)return;
        if(!staging.compareAndSet(false,true)){show("Другая установка уже подготавливается");return;}
        String expectedPackage=ModuleInventory.SPECS.get(index).pkg();
        Uri source=data.getData();
        new Thread(() -> {
            File staged = null;
            int sessionId = -1;
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            try {
                staged = File.createTempFile("module-", ".apk", getCacheDir());
                try (InputStream in = getContentResolver().openInputStream(source); OutputStream out = new FileOutputStream(staged)) {
                    if (in == null) throw new IllegalArgumentException("Empty input");
                    byte[] buffer = new byte[32768]; long count = 0; int n;
                    while ((n = in.read(buffer)) != -1) {
                        count += n; if (count > MAX_APK) throw new SecurityException("APK too large");
                        out.write(buffer, 0, n);
                    }
                }
                ArchiveGate.verify(this,staged,expectedPackage);
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(expectedPackage);
                params.setSize(staged.length());
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
                sessionId = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(sessionId)) {
                    try (InputStream in = new FileInputStream(staged); OutputStream out = session.openWrite("base.apk", 0, staged.length())) {
                        byte[] buffer = new byte[32768]; int n;
                        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                        session.fsync(out);
                    }
                    Intent callback = new Intent(this, InstallResultReceiver.class);
                    PendingIntent pending = PendingIntent.getBroadcast(this, sessionId, callback, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                    session.commit(pending.getIntentSender());
                }
                runOnUiThread(() -> show("Передано системному установщику Android"));
            } catch (Exception e) {
                if (sessionId >= 0) try { installer.abandonSession(sessionId); } catch (Exception ignored) {}
                runOnUiThread(() -> show("Установка отклонена: " + e.getMessage()));
            } finally {if(staged!=null)staged.delete();staging.set(false);}
        }).start();
    }
}
