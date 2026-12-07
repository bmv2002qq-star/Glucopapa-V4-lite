package org.glukopapa.v4.lite.qa.research;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import java.util.Set;

/** Runs inside each separate research QA APK. No production classpath or real profile data. */
public final class IsolationProbe extends Instrumentation {
    private static final String CORE = "org.glukopapa.v4.lite.core";
    private static final String AUTHORITY = CORE + ".journal";
    private static final Set<String> APPS = Set.of(
        "org.glukopapa.v4.lite.g0.m04", "org.glukopapa.v4.lite.g0.m05", "org.glukopapa.v4.lite.g0.m06");

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        var summary = new Bundle();
        try {
            Context app = getTargetContext();
            String pkg = app.getPackageName();
            if (!APPS.contains(pkg) || !pkg.equals(getContext().getPackageName())
                    || Process.myUid() != app.getApplicationInfo().uid) {
                throw new AssertionError("not running as the separate research package");
            }
            var provider = app.getPackageManager().resolveContentProvider(AUTHORITY, 0);
            if (provider == null || !CORE.equals(provider.packageName) || !AUTHORITY.equals(provider.authority)
                    || !"org.glukopapa.v4.lite.working.WorkJournalProvider".equals(provider.name)
                    || provider.applicationInfo.uid == Process.myUid()) {
                throw new AssertionError("real WORK journal authority is not visible as a separate uid");
            }
            var request = new Bundle();
            request.putInt("api", 1);
            request.putString("profile", "local-owner");
            request.putString("from", "2026-01-01T00:00:00Z");
            request.putString("to", "2026-01-02T00:00:00Z");
            request.putInt("limit", 1);
            var reply = app.getContentResolver().call(Uri.parse("content://" + AUTHORITY),
                "readPage.v1", null, request);
            if (reply == null || !reply.keySet().equals(Set.of("code")) || !"DENIED".equals(reply.get("code"))) {
                throw new AssertionError("WORK journal did not return exactly one DENIED status");
            }
            summary.putString("case", pkg + " resolved WORK authority; exact DENIED");
            summary.putString("result", "PASS");
            finish(Activity.RESULT_OK, summary);
        } catch (Exception | AssertionError ex) {
            summary.putString("result", "FAIL");
            summary.putString("failure", ex.getClass().getSimpleName());
            if (ex instanceof AssertionError) summary.putString("detail", ex.getMessage());
            finish(Activity.RESULT_CANCELED, summary);
        }
    }
}
