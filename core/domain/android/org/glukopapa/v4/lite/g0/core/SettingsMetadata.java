package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.os.Bundle;
import java.time.Instant;
/** Metadata only. No effective therapeutic settings or numeric parameter values. */
final class SettingsMetadata {
    static Bundle status(String value){var b=new Bundle();b.putString("status",value);return b;}
    static Bundle read(Context c){
        if(!c.getDatabasePath(TypedFixtureStore.DB).isFile())return status("NOT_AVAILABLE");
        try(var store=new TypedFixtureStore(c)){
            var snap=new SettingsFixtureStore(store).current("synthetic-p1");
            var effective=snap.effective();
            var b=status("UNKNOWN");b.putString("scope","TEST");b.putString("profile",snap.profile());
            b.putLong("epoch",snap.epoch());b.putLong("revision",snap.revision());
            b.putLong("settingsVersion",effective==null?0:effective.version());
            b.putString("recordStatus",effective==null?"ABSENT":effective.confirmedAt().isAfter(Instant.now())?"FUTURE_CONFIRMED":"RECORDED");
            b.putString("evidence","SETTINGS_NOT_PROVEN");
            return b;
        }catch(RuntimeException e){return status("NOT_AVAILABLE");}
    }
}
