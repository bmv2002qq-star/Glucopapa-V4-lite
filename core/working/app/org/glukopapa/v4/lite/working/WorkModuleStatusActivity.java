package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.PatternMatcher;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Local inventory and verified launch only; no permission changes, installation or journal data. */
public final class WorkModuleStatusActivity extends Activity {
    private WorkingOwnerState owner;
    private static final String MEAL_ACTIVITY="org.glukopapa.v4.lite.working.WorkMealEntryActivity";
    private static final String INJECTION_ACTIVITY="org.glukopapa.v4.lite.working.WorkInjectionEntryActivity";
    private TextView journal,meal,injection,launchStatus;
    private Button openMeal,openInjection;
    private boolean resumed;
    private final BroadcastReceiver modulePackageChanged=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(!resumed || isFinishing() || isDestroyed() || intent.getData()==null)return;
            var pkg=intent.getData().getSchemeSpecificPart();
            if(WorkingOwnerState.M01.equals(pkg) || WorkingOwnerState.M02.equals(pkg)
                || WorkingOwnerState.M03.equals(pkg))update();
        }
    };
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        owner=new WorkingOwnerState(this);
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(18*getResources().getDisplayMetrics().density);
        panel.setOnApplyWindowInsetsListener((view,insets)->{
            var bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
            view.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return insets;
        });
        var title=label(panel,"Модули V4 Lite");title.setTextSize(22);title.setAccessibilityHeading(true);
        label(panel,"Подпись, совместимость и выданный доступ проверяются отдельно. Это не проверка обмена данными.");
        journal=label(panel,"");meal=label(panel,"");injection=label(panel,"");
        openMeal=launchButton(panel,"Открыть «Мою тарелку»",ConfirmedFactWriter.Role.M02,WorkingOwnerState.M02,MEAL_ACTIVITY);
        openInjection=launchButton(panel,"Открыть «Инсулин»",ConfirmedFactWriter.Role.M03,WorkingOwnerState.M03,INJECTION_ACTIVITY);
        launchStatus=label(panel,"");
        var refresh=new Button(this);refresh.setText("Обновить список модулей");refresh.setOnClickListener(v->update());panel.addView(refresh);
        if(WorkCorePeripheralMode.LEGACY_SURFACES||WorkLedgerMode.functional()){
            var verify=new Button(this);verify.setText("Сверить APK модуля");verify.setEnabled(owner.ready());
            verify.setFilterTouchesWhenObscured(true);
            verify.setOnClickListener(v->{
                if(resumed && hasWindowFocus() && owner.ready())WorkCorePeripheralMode.openFileInspector(this,true);
            });
            panel.addView(verify);
        }
        if(WorkLedgerMode.functional() && WorkBuildFeatures.INSTALL_UI){
            var install=new Button(this);install.setText("Установить или обновить М01 из файла");
            install.setEnabled(owner.ready());install.setFilterTouchesWhenObscured(true);
            install.setOnClickListener(v->{
                if(resumed && hasWindowFocus() && owner.ready())WorkCorePeripheralMode.openFileInspector(this,false);
            });
            panel.addView(install);
        }
        var view=new ScrollView(this);view.addView(panel);setContentView(view);panel.requestApplyInsets();
    }
    private TextView label(LinearLayout panel,String text){
        var label=new TextView(this);label.setPadding(0,8,0,12);label.setText(text);panel.addView(label);return label;
    }
    @Override protected void onResume(){
        super.onResume();
        var changed=new IntentFilter(Intent.ACTION_PACKAGE_CHANGED);
        changed.addAction(Intent.ACTION_PACKAGE_ADDED);
        changed.addAction(Intent.ACTION_PACKAGE_REMOVED);
        changed.addAction(Intent.ACTION_PACKAGE_REPLACED);
        changed.addDataScheme("package");
        for(var pkg:new String[]{WorkingOwnerState.M01,WorkingOwnerState.M02,WorkingOwnerState.M03})
            changed.addDataSchemeSpecificPart(pkg,PatternMatcher.PATTERN_LITERAL);
        registerReceiver(modulePackageChanged,changed,Context.RECEIVER_NOT_EXPORTED);
        resumed=true;update();
    }
    @Override protected void onPause(){
        resumed=false;
        unregisterReceiver(modulePackageChanged);
        super.onPause();
    }
    private Button launchButton(LinearLayout panel,String title,ConfirmedFactWriter.Role role,String pkg,String activity){
        var button=new Button(this);button.setText(title);button.setEnabled(false);
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(v->openModule(role,pkg,activity));panel.addView(button);return button;
    }
    private ComponentName launchTarget(ConfirmedFactWriter.Role role,String pkg,String activity){
        try {
            long grant=owner.recordGrant(role);
            if(grant==0)return null;
            var stamp=WorkInstalledModule.currentStamp(this,pkg);
            if(stamp==null || !stamp.enabled() || !WorkInstalledModule.installedMatches(this,pkg,stamp.version()))return null;
            var pm=getPackageManager();
            var forUid=pm.getPackagesForUid(stamp.uid());
            if(forUid==null || forUid.length!=1 || !pkg.equals(forUid[0]))return null;
            var target=new ComponentName(pkg,activity);
            var info=pm.getActivityInfo(target,PackageManager.ComponentInfoFlags.of(0));
            if(!info.enabled || !info.exported || !pkg.equals(info.packageName) || !activity.equals(info.name)
                || info.applicationInfo==null || info.applicationInfo.uid!=stamp.uid())return null;
            return owner.recordGrant(role)==grant && stamp.equals(WorkInstalledModule.currentStamp(this,pkg))?target:null;
        }catch(PackageManager.NameNotFoundException|RuntimeException unavailable){return null;}
    }
    private void openModule(ConfirmedFactWriter.Role role,String pkg,String activity){
        if(!resumed || !hasWindowFocus() || isFinishing())return;
        var target=launchTarget(role,pkg,activity);
        if(target!=null){
            try {startActivity(new Intent().setComponent(target));return;}
            catch(android.content.ActivityNotFoundException|SecurityException unavailable){/* re-read state */}
        }
        update();launchStatus.setText("Модуль недоступен: проверьте установку и разрешение в CORE.");
    }
    private void update(){
        journal.setText("Журнал: "+status(WorkingOwnerState.M01,WorkPairPins.M01,owner.enabled()));
        meal.setText("Моя тарелка: "+status(WorkingOwnerState.M02,WorkPairPins.M02,
            owner.recordGrant(ConfirmedFactWriter.Role.M02)>0));
        injection.setText("Инсулин: "+status(WorkingOwnerState.M03,WorkPairPins.M03,
            owner.recordGrant(ConfirmedFactWriter.Role.M03)>0));
        openMeal.setEnabled(launchTarget(ConfirmedFactWriter.Role.M02,WorkingOwnerState.M02,MEAL_ACTIVITY)!=null);
        openInjection.setEnabled(launchTarget(ConfirmedFactWriter.Role.M03,WorkingOwnerState.M03,INJECTION_ACTIVITY)!=null);
        launchStatus.setText("");
    }
    private String status(String pkg,String expected,boolean granted){
        var pm=getPackageManager();
        try {
            var info=pm.getPackageInfo(pkg,WorkInstalledModule.FLAGS);
            var app=info.applicationInfo;
            if(app==null || !pkg.equals(info.packageName))return "состояние недоступно.";
            var setting=pm.getApplicationEnabledSetting(pkg);
            if(!app.enabled || setting==PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                || setting==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                || setting==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED)return "отключён в Android.";
            if(expected.isEmpty())return "установлен, подпись не настроена.";
            var signers=info.signingInfo==null?null:info.signingInfo.getApkContentsSigners();
            var packages=pm.getPackagesForUid(app.uid);
            if(signers==null || signers.length!=1 || packages==null || packages.length!=1 || !pkg.equals(packages[0])
                || !expected.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray()))))
                return "подпись или пакет не подтверждены.";
            String prefix="версия "+info.getLongVersionCode()+", подпись совпадает, ";
            if(!WorkInstalledModule.compatible(WorkInstalledModule.identity(info)))
                return prefix+"несовместим с CORE.";
            return prefix+(granted?"разрешение выдано.":"разрешение не выдано.");
        }catch(PackageManager.NameNotFoundException absent){return "не установлен.";}
        catch(SecurityException|java.security.GeneralSecurityException|IllegalArgumentException unavailable){return "состояние недоступно.";}
    }
}
