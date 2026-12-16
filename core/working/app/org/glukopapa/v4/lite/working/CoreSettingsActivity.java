package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Owner-only navigation. This screen performs no automatic data writes or network calls. */
public final class CoreSettingsActivity extends Activity {
    private boolean ready(){
        return WorkLedgerMode.functional() && WorkLedgerMode.canStart(this)
                && new WorkingOwnerState(this).ready();
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!ready()){finish();return;}
        var scroll=new ScrollView(this);
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        panel.setOnApplyWindowInsetsListener((view,insets)->{
            var bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            view.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);
            return insets;
        });
        var title=new TextView(this);title.setText("Настройки");
        title.setTextSize(24);title.setAccessibilityHeading(true);panel.addView(title);
        row(panel,"Ручные настройки",()->WorkOwnerParameterNotes.open(this));
        row(panel,"Экспорт: зашифрованная копия журнала",()->WorkLedgerMode.openExport(this));
        if(WorkLedgerMode.FILES&&(WorkBuildFeatures.PERSONAL_RECOVERY||WorkBuildFeatures.STANDALONE_RESTORE)){
            row(panel,"Восстановить из копии",()->WorkLedgerMode.openFiles(this));
        }
        row(panel,"Диагностика xDrip",()->startActivity(new Intent(this,WorkSourceStatusActivity.class)
                .setAction(WorkSourceStatusActivity.SETTINGS_STATUS_ONLY)));
        row(panel,"Модули",()->startActivity(new Intent(this,PlanSummaryModuleActivity.class)));
        scroll.addView(panel);setContentView(scroll);panel.requestApplyInsets();
    }

    @Override protected void onResume(){
        super.onResume();
        if(!ready())finish();
    }

    private void row(LinearLayout panel,String text,Runnable action){
        var button=new Button(this);button.setText(text);button.setAllCaps(false);
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(v->{
            if(!ready()){finish();return;}
            if(hasWindowFocus())action.run();
        });
        panel.addView(button);
    }
}
