package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.Executors;

/** Installed in the disposable QA APK only. No external action may approve or inject a draft. */
public final class FlowOwnerActivity extends Activity {
    private TextView status;
    private AlertDialog visible;
    private final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor();
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        var padding=Math.round(16*getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left+padding,bars.top+padding,bars.right+padding,bars.bottom+padding);return i;
        });
        var open=new Button(this);open.setText("Проверить предложение");root.addView(open);
        status=new TextView(this);status.setText("Ожидание решения владельца.");root.addView(status);
        open.setOnClickListener(v->present());
        setContentView(root);root.requestApplyInsets();
    }
    private void present() {
        if(visible!=null && visible.isShowing()) return;
        var inbox=StageProbeProvider.offered();
        var offer=inbox==null?null:inbox.currentForNativeUi();
        if(offer==null) { status.setText("Нет предложения.");return; }
        visible=WorkingFactReviewDialog.show(this,offer.review(),offer.draft(),worker,result->{
            status.setText(result.code()==WorkingFactIntake.Code.OK?"Факт сохранён.":"Факт не сохранён.");
            inbox.dismissFromNativeUi(offer);
        });
    }
    @Override protected void onStop() {
        if(visible!=null) { visible.dismiss();visible=null; }
        super.onStop();
    }
    @Override protected void onDestroy() { worker.shutdownNow();super.onDestroy(); }
}
