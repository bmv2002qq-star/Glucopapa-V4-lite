package org.glukopapa.v4.lite.research;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Bundle;
import org.glukopapa.v4.lite.working.TestTimelineUi;

/** Exported only as the launcher of the isolated, synthetic-only ledger probe. */
public final class JournalTimelineTestActivity extends Activity {
    private TestTimelineUi ui;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE)
            || (getApplicationInfo().flags & ApplicationInfo.FLAG_TEST_ONLY)==0
            || !"org.glukopapa.v4.lite.core.ledgerprobe".equals(getPackageName())){
            finish();return;
        }
        // No incoming intent data, extras, user files or network are read by this entry point.
        ui=new TestTimelineUi(this,state==null || state.getBoolean("test_show_cgm",true));
        setContentView(ui.view());
    }

    @Override protected void onDestroy(){
        if(ui!=null)ui.dispose();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        if(ui!=null)state.putBoolean("test_show_cgm",ui.showsCgm());
    }
}
