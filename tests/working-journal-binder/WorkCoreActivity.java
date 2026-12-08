package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/** Test-only endpoint; never compiled into WORK CORE. */
public final class WorkCoreActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        var intent=getIntent();
        var text=new TextView(this);
        text.setText(Intent.ACTION_MAIN.equals(intent.getAction()) && intent.getData()==null
            && intent.getClipData()==null && (intent.getExtras()==null || intent.getExtras().isEmpty())
            ? "SPARSE_HOME_FIXTURE_NO_DATA" : "SPARSE_HOME_FIXTURE_UNEXPECTED_DATA");
        setContentView(text);
    }
}
