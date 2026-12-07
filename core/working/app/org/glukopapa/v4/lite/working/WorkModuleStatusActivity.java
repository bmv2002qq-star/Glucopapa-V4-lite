package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Local inventory only: no permission changes, install actions, or journal data. */
public final class WorkModuleStatusActivity extends Activity {
    private WorkingOwnerState owner;
    private TextView journal,meal,injection;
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
        label(panel,"Подпись и выданный доступ проверяются отдельно. Это не проверка обмена данными.");
        journal=label(panel,"");meal=label(panel,"");injection=label(panel,"");
        var refresh=new Button(this);refresh.setText("Обновить список модулей");refresh.setOnClickListener(v->update());panel.addView(refresh);
        var verify=new Button(this);verify.setText("Сверить APK модуля");verify.setEnabled(owner.ready());
        verify.setOnClickListener(v->startActivity(new android.content.Intent(this,WorkModuleInspectionActivity.class)
            .putExtra(WorkModuleInspectionActivity.READ_ONLY,true)));panel.addView(verify);
        var view=new ScrollView(this);view.addView(panel);setContentView(view);panel.requestApplyInsets();
    }
    private TextView label(LinearLayout panel,String text){
        var label=new TextView(this);label.setPadding(0,8,0,12);label.setText(text);panel.addView(label);return label;
    }
    @Override protected void onResume(){super.onResume();update();}
    private void update(){
        journal.setText("Журнал: "+status(WorkingOwnerState.M01,WorkPairPins.M01,owner.enabled()));
        meal.setText("Моя тарелка: "+status(WorkingOwnerState.M02,WorkPairPins.M02,
            owner.recordGrant(ConfirmedFactWriter.Role.M02)>0));
        injection.setText("Инсулин: "+status(WorkingOwnerState.M03,WorkPairPins.M03,
            owner.recordGrant(ConfirmedFactWriter.Role.M03)>0));
    }
    private String status(String pkg,String expected,boolean granted){
        var pm=getPackageManager();
        try {
            var info=pm.getPackageInfo(pkg,PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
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
            return "версия "+info.getLongVersionCode()+", подпись совпадает, "+(granted?"разрешение выдано.":"разрешение не выдано.");
        }catch(PackageManager.NameNotFoundException absent){return "не установлен.";}
        catch(SecurityException|java.security.GeneralSecurityException|IllegalArgumentException unavailable){return "состояние недоступно.";}
    }
}
