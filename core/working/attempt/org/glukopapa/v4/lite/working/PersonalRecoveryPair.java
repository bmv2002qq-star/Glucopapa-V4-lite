package org.glukopapa.v4.lite.working;

import android.content.Context;
import static org.glukopapa.v4.lite.working.PersonalRecoveryPeerContract.*;

/** Pinned real compatibility snapshot for the personal first-recovery flow; immutable, no write grant. */
record PersonalRecoveryPair(Stamp core,Stamp m02,Stamp m03) {
    static PersonalRecoveryPair checked(Context host){
        try{
            if(host==null || !CORE.equals(host.getPackageName()) || !WorkLedgerMode.canStart(host)
                || android.os.Looper.myLooper()==android.os.Looper.getMainLooper())return null;
            var pm=host.getPackageManager();
            var core=stamp(pm,CORE,null);
            var meal=stamp(pm,M02,WorkPairPins.M02);
            var injection=stamp(pm,M03,WorkPairPins.M03);
            if(core==null || meal==null || injection==null || core.uid()!=android.os.Process.myUid()
                || meal.uid()==core.uid() || injection.uid()==core.uid() || meal.uid()==injection.uid())return null;
            var snapshot=new PersonalRecoveryPair(core,meal,injection);
            return probe(host,core,meal) && probe(host,core,injection) && snapshot.stillCurrent(host)?snapshot:null;
        }catch(RuntimeException denied){return null;}
    }
    boolean stillCurrent(Context host){
        return WorkLedgerMode.canStart(host) && current(host,core) && current(host,m02) && current(host,m03);
    }
}
