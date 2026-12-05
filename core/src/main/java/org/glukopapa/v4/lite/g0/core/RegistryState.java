package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.content.SharedPreferences;
final class RegistryState {
    private RegistryState() {}
    static boolean enabled(Context c) { return c.getSharedPreferences("registry",0).getBoolean("m01Enabled",true); }
    static long generation(Context c) { return c.getSharedPreferences("registry",0).getLong("m01Generation",0); }
    static synchronized void setEnabled(Context c,boolean enabled) {
        SharedPreferences prefs=c.getSharedPreferences("registry",0);
        long next=Math.addExact(generation(c),1);
        if(!prefs.edit().putBoolean("m01Enabled",enabled).putLong("m01Generation",next).commit())
            throw new IllegalStateException("Registry write failed");
    }
}
