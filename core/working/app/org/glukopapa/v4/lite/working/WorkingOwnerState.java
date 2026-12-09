package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.SharedPreferences;

final class WorkingOwnerState {
    static final String PROFILE="local-owner";
    static final Object RECORD_GRANTS_LOCK=new Object();
    static final String M02="org.glukopapa.v4.lite.m02",M03="org.glukopapa.v4.lite.m03";
    static final String M01="org.glukopapa.v4.lite.m01";
    private final SharedPreferences prefs;
    WorkingOwnerState(Context context) { prefs=context.getSharedPreferences("working-owner",Context.MODE_PRIVATE); }
    // Eligibility for the recovery/receipt test harness, not an owner grant.
    static boolean recoveryFixtureAllowed(Context context,boolean protectedFirstRestore) {
        if(context==null || android.os.Build.VERSION.SDK_INT!=36 || !"ranchu".equals(android.os.Build.HARDWARE))
            return false;
        if(!protectedFirstRestore)return true; // historical isolated QA paths
        var app=context.getApplicationInfo();
        return app!=null && (app.flags&android.content.pm.ApplicationInfo.FLAG_TEST_ONLY)!=0;
    }
    boolean ready() { return prefs.getBoolean("ownerConfigured",false); }
    long grant() { return ready()?prefs.getLong("journalGrant",0):0; }
    boolean initialize(CoreFactLedger ledger) {
        ledger.initializeProfile(PROFILE);
        return prefs.edit().putBoolean("ownerConfigured",true).commit();
    }
    boolean toggle() {
        synchronized(RECORD_GRANTS_LOCK) {
            if (!ready()) return false;
            long current=prefs.getLong("journalGrant",0);
            if (current<0 || current==Long.MAX_VALUE) return false;
            return prefs.edit().putLong("journalGrant",current+1).commit();
        }
    }
    boolean firstRestoreAccessUnused() {
        synchronized(RECORD_GRANTS_LOCK) {
            try {
                return ready() && prefs.getLong("journalGrant",0)==0
                    && prefs.getLong("mealRecordGrant",0)==0 && prefs.getLong("injectionRecordGrant",0)==0;
            } catch(RuntimeException unavailable) {return false;}
        }
    }
    interface RestoreWrite {void apply() throws java.io.IOException;}
    void withFirstRestoreWrite(RestoreWrite write) throws java.io.IOException {
        synchronized(RECORD_GRANTS_LOCK) {
            if(!firstRestoreAccessUnused())throw new java.io.IOException("Owner has granted module access");
            write.apply();
        }
    }
    boolean enabled() { return (grant() & 1)!=0; }
    private static String recordKey(ConfirmedFactWriter.Role r) {
        return r==ConfirmedFactWriter.Role.M02?"mealRecordGrant":"injectionRecordGrant";
    }
    long recordGrant(ConfirmedFactWriter.Role r) {
        if(!ready() || r==null) return 0;
        long n=prefs.getLong(recordKey(r),0);
        return n>0 && (n&1)!=0?n:0;
    }
    boolean toggleRecord(ConfirmedFactWriter.Role r) {
        if(r==null) return false;
        synchronized(RECORD_GRANTS_LOCK) {
            if(!ready()) return false;
            String key=recordKey(r);
            long prior=prefs.getLong(key,0);
            if(prior<0 || prior==Long.MAX_VALUE) return false;
            return prefs.edit().putLong(key,prior+1).commit();
        }
    }
}
