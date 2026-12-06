package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.SharedPreferences;

final class WorkingOwnerState {
    static final String PROFILE="local-owner";
    static final String M01="org.glukopapa.v4.lite.m01";
    private final SharedPreferences prefs;
    WorkingOwnerState(Context context) { prefs=context.getSharedPreferences("working-owner",Context.MODE_PRIVATE); }
    boolean ready() { return prefs.getBoolean("ownerConfigured",false); }
    long grant() { return ready()?prefs.getLong("journalGrant",0):0; }
    boolean initialize(CoreFactLedger ledger) {
        ledger.initializeProfile(PROFILE);
        return prefs.edit().putBoolean("ownerConfigured",true).commit();
    }
    boolean toggle() {
        if (!ready()) return false;
        long current=prefs.getLong("journalGrant",0);
        if (current<0 || current==Long.MAX_VALUE) return false;
        return prefs.edit().putLong("journalGrant",current+1).commit();
    }
    boolean enabled() { return (grant() & 1)!=0; }
}
