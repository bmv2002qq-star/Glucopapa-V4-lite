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
        android.widget.LinearLayout root=new android.widget.LinearLayout(this);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        root.addView(text);
        var component=new android.content.ComponentName(this,getPackageName()+".JournalActivity");
        try {
            getPackageManager().getActivityInfo(component,0);
            var open=new android.widget.Button(this);open.setText("Журнал записей");
            open.setOnClickListener(v->startActivity(new android.content.Intent().setComponent(component)));
            root.addView(open);
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        setContentView(root);
        try (Cursor c = getContentResolver().query(Uri.parse(Probe.URI),null,null,null,null)) {
            if (c == null || !c.moveToFirst()) throw new IllegalStateException("CORE unavailable");
            text.setText("М01 — G0\nВерсия: " + getPackageManager().getPackageInfo(getPackageName(),0).versionName + "\nМаркер CORE: " + c.getString(0));
        } catch (Exception e) { text.setText("CORE недоступен или М01 отключён"); }
    }
}
