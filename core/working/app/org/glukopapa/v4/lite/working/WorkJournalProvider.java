package org.glukopapa.v4.lite.working;

import java.util.Set;
import org.glukopapa.v4.lite.security.AccessPolicy;

public final class WorkJournalProvider extends WorkingJournalContentPort {
    private CoreFactLedger ledger;
    private WorkingOwnerState owner;
    private long portForGrant=-1;
    private WorkingJournalPort current;
    @Override public boolean onCreate() {
        var context=getContext();
        if (context==null || !"org.glukopapa.v4.lite.core".equals(context.getPackageName()) || !WorkLedgerMode.canStart(context)) return false;
        owner=new WorkingOwnerState(context);
        ledger=new CoreFactLedger(context);
        return true;
    }
    @Override boolean publishesAmendments(){return WorkLedgerMode.functional();}
    @Override boolean publishesChangeTag(){return WorkBuildFeatures.JOURNAL_HEAD_PROBE && WorkLedgerMode.functional();}
    @Override synchronized WorkingJournalPort journal() {
        if (owner==null || WorkCorePeripheralMode.installBlocked(getContext())) return null;
        long grant=owner.grant();
        if ((grant&1)==0) { current=null; portForGrant=-1; return null; }
        if (current==null || portForGrant!=grant) {
            var p=new AccessPolicy.Registry(AccessPolicy.Module.M01,WorkingOwnerState.M01,WorkPairPins.M01,
                AccessPolicy.Domain.WORK,1,1,true,WorkingOwnerState.PROFILE,Set.of(AccessPolicy.Port.READ_PAGE));
            current=WorkingJournalPort.forBinder(getContext(),
                pkg->!WorkCorePeripheralMode.installBlocked(getContext()) && owner.grant()==grant && WorkingOwnerState.M01.equals(pkg)?p:null,
                ()->{
                    if (owner.grant()!=grant || WorkCorePeripheralMode.installBlocked(getContext())) return null;
                    var head=ledger.head(WorkingOwnerState.PROFILE);
                    return head==null?null:new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,head.epoch());
                },
                WorkLedgerMode.reader(ledger,()->owner.grant()==grant && !WorkCorePeripheralMode.installBlocked(getContext())
                    ?WorkingOwnerState.PROFILE:null));
            portForGrant=grant;
        }
        return current;
    }
}
