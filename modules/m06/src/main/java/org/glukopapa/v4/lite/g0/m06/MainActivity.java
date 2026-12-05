package org.glukopapa.v4.lite.g0.m06;
import android.app.Activity;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.glukopapa.v4.lite.contract.ResultStamp;
/** No model implementation, permissions, medical data, numerical output or treatment actions. */
public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(32,32,32,32);
        var title=new TextView(this);title.setText("M06 — Калькулятор");title.setTextSize(24);root.addView(title);
        var status=new TextView(this);status.setText("Статус: "+ResultStamp.Status.UNKNOWN.name()+"\nНе подтверждены совместимые входы и испытательное ядро.\nЧисленный результат недоступен.\nНе для лечения.");root.addView(status);
        setContentView(root);
    }
}
