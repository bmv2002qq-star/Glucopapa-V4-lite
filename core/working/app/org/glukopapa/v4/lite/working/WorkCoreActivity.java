package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class WorkCoreActivity extends Activity {
    private WorkingOwnerState owner;
    private TextView status;
    private Button profile, access, open;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        owner=new WorkingOwnerState(this);
        var panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(18*getResources().getDisplayMetrics().density);
        panel.setPadding(pad,pad,pad,pad);
        panel.setOnApplyWindowInsetsListener((view,insets)->{
            var bars=insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);
            return insets;
        });
        status=new TextView(this); panel.addView(status);
        profile=button(panel,"Создать локальный профиль",()->{
            try (var ledger=new CoreFactLedger(this)) {
                if(!owner.initialize(ledger)) { status.setText("Не удалось сохранить профиль."); return; }
            } catch (RuntimeException e) { status.setText("Хранилище недоступно."); return; }
            refresh();
        });
        access=button(panel,"Разрешить журнал",()->{
            if (!owner.enabled() && !trusted()) { status.setText("Установите журнал с доверенной подписью."); return; }
            if(!owner.toggle()) { status.setText("Не удалось сохранить доступ."); return; }
            refresh();
        });
        open=button(panel,"Открыть журнал",()->{
            if (!owner.enabled() || !trusted()) { refresh(); return; }
            try {
                startActivity(new Intent().setClassName(WorkingOwnerState.M01,
                    "org.glukopapa.v4.lite.m01.WorkJournalActivity"));
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                status.setText("Не удалось открыть журнал.");
            }
        });
        setContentView(panel);
        panel.requestApplyInsets();
    }
    @Override protected void onResume() { super.onResume(); refresh(); }
    private Button button(LinearLayout parent,String text,Runnable action) {
        var b=new Button(this);b.setText(text);b.setOnClickListener(v->action.run());parent.addView(b);return b;
    }
    private void refresh() {
        boolean ready=owner.ready(), enabled=owner.enabled();
        status.setText(!ready?"Локальный профиль не создан.":enabled?"Доступ к журналу разрешён.":"Доступ к журналу отключён.");
        profile.setEnabled(!ready);access.setEnabled(ready);
        access.setText(enabled?"Отключить журнал":"Разрешить журнал");
        open.setEnabled(enabled && trusted());
    }
    private boolean trusted() {
        try {
            var p=getPackageManager().getPackageInfo(WorkingOwnerState.M01,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
            var s=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
            return p.applicationInfo!=null && p.applicationInfo.enabled && s!=null && s.length==1
                && WorkPairPins.M01.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray())));
        } catch(PackageManager.NameNotFoundException | java.security.NoSuchAlgorithmException | SecurityException e) { return false; }
    }
}
