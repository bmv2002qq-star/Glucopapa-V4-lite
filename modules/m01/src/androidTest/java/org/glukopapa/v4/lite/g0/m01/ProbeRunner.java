package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import org.glukopapa.v4.lite.contract.Probe;
public final class ProbeRunner extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context context = getTargetContext();
            try (Cursor c = context.getContentResolver().query(Uri.parse(Probe.URI),null,null,null,null)) {
                if (c == null || !c.moveToFirst() || c.getInt(1) != Probe.API) throw new IllegalStateException("Invalid response");
                String marker = c.getString(0);
                java.util.UUID.fromString(marker);
                result.putString("marker", marker);
                result.putLong("moduleVersion", context.getPackageManager().getPackageInfo(context.getPackageName(),0).getLongVersionCode());
                result.putLong("coreVersion", context.getPackageManager().getPackageInfo(Probe.CORE,0).getLongVersionCode());
                result.putString("result", "PASS");
            }
            finish(Activity.RESULT_OK, result);
        } catch (Exception e) {
            result.putString("result","FAIL");
            result.putString("error", e.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
