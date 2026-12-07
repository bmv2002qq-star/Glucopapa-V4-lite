package org.glukopapa.v4.lite.working;

import android.app.Application;

/** CORE has no secondary process. Clean known staging paths before any backup is opened. */
public final class WorkCoreApplication extends Application {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        WorkLedgerMode.attach(this);
    }
    @Override public void onCreate() {
        super.onCreate();
        if(WorkLedgerMode.functional())return;
        synchronized(WorkingBackupStage.LOCK) {
            try { WorkingBackupStage.discardAbandoned(getCacheDir().toPath().resolve("core-backup-stage")); }
            catch(java.io.IOException | RuntimeException e) {
                // Backup creation/preview retries safely and fails closed if cleaning is unavailable.
                android.util.Log.w("GlucoPapaCore","Backup cache cleanup deferred");
            }
        }
    }
}
