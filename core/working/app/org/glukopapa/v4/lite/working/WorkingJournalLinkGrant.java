package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.Intent;
import java.util.Set;

/** Internal CORE-only grant for an already validated journal selection and explicit owner review. */
final class WorkingJournalLinkGrant {
    static final String ACTION="org.glukopapa.v4.lite.core.OPEN_EXACT_JOURNAL_INTERNAL";
    static final String FACT="journalFactId",UID="journalCallerUid",GRANT="journalCallerGrant",UPDATED="journalCallerUpdated";
    record Exact(String id,int uid,long grant,long updated) {}
    private WorkingJournalLinkGrant(){}
    static boolean factId(String s){
        return s!=null && s.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    }
    static Exact parse(Intent intent) {
        try {
            if(intent==null || !ACTION.equals(intent.getAction()) || intent.getData()!=null || intent.getClipData()!=null)
                return null;
            var extras=intent.getExtras();
            if(extras==null || !extras.keySet().equals(Set.of(FACT,UID,GRANT,UPDATED)))return null;
            return decode(extras,extras.getString(FACT));
        }catch(RuntimeException invalid){return null;}
    }
    static Intent bindCorrection(Intent intent,Exact request) {
        return intent.putExtra(UID,request.uid()).putExtra(GRANT,request.grant()).putExtra(UPDATED,request.updated());
    }
    static Exact parseCorrection(Intent intent,String id) {
        try {
            var extras=intent.getExtras();
            if(intent.getData()!=null || intent.getClipData()!=null || extras==null
                || !extras.keySet().equals(Set.of("fact","epoch","revision","sequence",UID,GRANT,UPDATED)))return null;
            return decode(extras,id);
        }catch(RuntimeException invalid){return null;}
    }
    private static Exact decode(android.os.Bundle extras,String id) {
        var request=new Exact(id,extras.getInt(UID,-1),extras.getLong(GRANT,-1),extras.getLong(UPDATED,-1));
        return factId(request.id()) && request.uid()>=android.os.Process.FIRST_APPLICATION_UID
            && request.grant()>0 && (request.grant()&1L)==1L && request.updated()>0?request:null;
    }
    static boolean stillAllowed(Context c,WorkingOwnerState owner,Exact request){
        if(request==null || !owner.ready() || !owner.enabled() || owner.grant()!=request.grant()
            || WorkCorePeripheralMode.installBlocked(c) || !WorkLedgerMode.functional() || !WorkLedgerMode.canStart(c))return false;
        try {
            var pkg=WorkingOwnerState.M01;
            var stamp=WorkInstalledModule.currentStamp(c,pkg);
            if(stamp==null || !stamp.enabled() || stamp.uid()!=request.uid() || stamp.lastUpdateTime()!=request.updated()
                || !WorkInstalledModule.installedMatches(c,pkg,stamp.version()))return false;
            var uidPackages=c.getPackageManager().getPackagesForUid(request.uid());
            return uidPackages!=null && uidPackages.length==1 && pkg.equals(uidPackages[0])
                && owner.grant()==request.grant() && stamp.equals(WorkInstalledModule.currentStamp(c,pkg));
        }catch(RuntimeException denied){return false;}
    }
}
