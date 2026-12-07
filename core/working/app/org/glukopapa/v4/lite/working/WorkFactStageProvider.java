package org.glukopapa.v4.lite.working;

import android.os.SystemClock;
import java.time.Instant;
import java.util.Set;
import static org.glukopapa.v4.lite.security.AccessPolicy.*;

public final class WorkFactStageProvider extends WorkingFactProposalProvider {
    private static volatile WorkFactStageProvider local;
    private WorkingFactReviewInbox queue;
    private WorkingOwnerState owner;
    private CoreFactLedger ledger;
    @Override public boolean onCreate() {
        var c=getContext();
        if(c==null || !c.getPackageName().equals("org.glukopapa.v4.lite.core")) return false;
        owner=new WorkingOwnerState(c);
        ledger=new CoreFactLedger(c);
        queue=new WorkingFactReviewInbox(new ConfirmedFactWriter(ledger),Instant::now,SystemClock::elapsedRealtime);
        local=this;
        return true;
    }
    static WorkingFactIntake.Reply lookupFromBinder(String profile,int api,String request) {
        var source=local;
        if(source==null || source.ledger==null) return WorkingFactIntake.Reply.empty(WorkingFactIntake.Code.UNAVAILABLE);
        synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK) {
            var intake=new WorkingFactIntake((op,p,v)->{
                if(op!=WorkingFactIntake.Operation.RECEIPT) return null;
                return AndroidWorkingCaller.lookupScope(source.getContext(),source.registry(),source.ownerState(),p,v);
            },new ConfirmedFactWriter(source.ledger),Instant::now);
            return intake.receipt(profile,api,request);
        }
    }
    static WorkingFactReviewInbox inProcess() {
        var p=local;return p==null?null:p.queue;
    }
    static String pinned(ConfirmedFactWriter.Role r) {
        return r==ConfirmedFactWriter.Role.M02?WorkPairPins.M02:WorkPairPins.M03;
    }
    @Override WorkingFactReviewInbox inbox() { return queue; }
    @Override WorkingIpcGate.RegistryStore registry() {
        return p->{
            var role=switch(p) {
                case WorkingOwnerState.M02 -> ConfirmedFactWriter.Role.M02;
                case WorkingOwnerState.M03 -> ConfirmedFactWriter.Role.M03;
                default -> null;
            };
            if(role==null || pinned(role).isEmpty() || owner.recordGrant(role)==0) return null;
            boolean meal=role==ConfirmedFactWriter.Role.M02;
            return new Registry(meal?org.glukopapa.v4.lite.security.AccessPolicy.Module.M02:
                org.glukopapa.v4.lite.security.AccessPolicy.Module.M03,p,pinned(role),Domain.WORK,1,1,true,
                WorkingOwnerState.PROFILE,Set.of(meal?Port.SUBMIT_MEAL_FACT:Port.SUBMIT_INJECTION_FACT,Port.LOOKUP_RECEIPT));
        };
    }
    static WorkFactStageProvider boundTrialService() {return WorkLedgerMode.V2?local:null;}
    ConfirmedFactWriter boundTrialWriter() {
        if(!WorkLedgerMode.V2)throw new IllegalStateException("Trial only");
        return new ConfirmedFactWriter(ledger);
    }
    DeferredFactAuthorization.OwnerState boundTrialOwner() {
        return WorkLedgerMode.V2?ownerScope(true):role->null;
    }
    @Override DeferredFactAuthorization.OwnerState ownerState() {return ownerScope(false);}
    private DeferredFactAuthorization.OwnerState ownerScope(boolean boundTrial) {
        return role->{
            long grant=owner.recordGrant(role);
            if(grant==0 || pinned(role).isEmpty()) return null;
            try {
                var head=ledger.head(WorkingOwnerState.PROFILE);
                // The current companion protocol has no durable request epoch. In the trial,
                // do not let a pending request (even one absent from the restored archive)
                // silently acquire a new epoch. The separate journal read port is unaffected.
                if(head==null || (WorkLedgerMode.V2 && !boundTrial && head.epoch()!=0))return null;
                return new DeferredFactAuthorization.Active(WorkingOwnerState.PROFILE,head.epoch(),grant);
            } catch(android.database.sqlite.SQLiteException error) { return null; }
        };
    }
}
