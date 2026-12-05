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
        setContentView(text);
    }
}
