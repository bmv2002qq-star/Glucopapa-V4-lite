package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.os.Build;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** Technical V2 is a separate fresh-install profile. Never open unmarked prior data to decide. */
final class WorkFunctionalLedgerGate {
    private static volatile boolean permitted;
    private WorkFunctionalLedgerGate(){}

    static synchronized boolean prepare(Context context){
        permitted=false;
        if(context==null || Build.VERSION.SDK_INT!=36
            || !"org.glukopapa.v4.lite.core".equals(context.getPackageName()))return false;
        try {
            var state=context.getSharedPreferences("functional-ledger-v2",Context.MODE_PRIVATE);
            int marker=state.getInt("freshProfileVersion",0);
            if(marker==0) {
                for(String suffix:new String[]{"","-wal","-shm","-journal"}) {
                    if(!Files.notExists(context.getDatabasePath(CoreFactLedger.DB+suffix).toPath(),
                        LinkOption.NOFOLLOW_LINKS))return false;
                }
                if(!state.edit().putInt("freshProfileVersion",2).commit())return false;
            } else if(marker!=2)return false;
            permitted=true;
            return true;
        }catch(RuntimeException unavailable){return false;}
    }

    static boolean canStart(Context context){
        return permitted && context!=null && "org.glukopapa.v4.lite.core".equals(context.getPackageName());
    }
}
