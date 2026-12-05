package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;
import org.glukopapa.v4.lite.contract.Probe;

public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setPadding(32,32,32,32);
        setContentView(text);
        try (Cursor c = getContentResolver().query(Uri.parse(Probe.URI),null,null,null,null)) {
            if (c == null || !c.moveToFirst()) throw new IllegalStateException("CORE unavailable");
            text.setText("М01 — G0\nВерсия: " + getPackageManager().getPackageInfo(getPackageName(),0).versionName + "\nМаркер CORE: " + c.getString(0));
        } catch (Exception e) { text.setText("CORE недоступен или М01 отключён"); }
    }
}
