package org.glukopapa.v4.lite.g0.m05;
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
        var title=new TextView(this);title.setText("M05 — IOB");title.setTextSize(24);root.addView(title);
        var status=new TextView(this);status.setText("Статус: "+ResultStamp.Status.UNKNOWN.name()+"\nНе подтверждены полнота истории быстрых инъекций и версия модели.\nЧисленный результат недоступен.\nНе для лечения.");root.addView(status);
        var component=new android.content.ComponentName(this,"org.glukopapa.v4.lite.research.InputInventoryActivity");
        try{
            getPackageManager().getActivityInfo(component,0);
            var button=new android.widget.Button(this);button.setText("Проверить испытательные входы CORE");
            button.setOnClickListener(v->startActivity(new android.content.Intent().setComponent(component)));root.addView(button);
        }catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
        setContentView(root);
    }
}
