package org.glukopapa.v4.lite.g0.m02;
import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        TextView text=new TextView(this);
        text.setPadding(32,32,32,32);
        text.setText("М02 — Моя тарелка\nТехнический стенд G0.\nРабочий учёт и лечебные расчёты недоступны.");
        var layout=new android.widget.LinearLayout(this);layout.setOrientation(android.widget.LinearLayout.VERTICAL);layout.addView(text);
        var component=new android.content.ComponentName(this,getPackageName()+".RecordActivity");
        try{
            getPackageManager().getActivityInfo(component,0);
            var b=new android.widget.Button(this);b.setText("Испытательный учёт");layout.addView(b);
            b.setOnClickListener(v->startActivity(new android.content.Intent().setComponent(component)));
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        setContentView(layout);
    }
}
