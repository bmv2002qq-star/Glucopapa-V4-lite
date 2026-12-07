package org.glukopapa.v4.lite.working;

import android.os.SystemClock;
import java.time.Instant;
import java.util.Set;
import static org.glukopapa.v4.lite.security.AccessPolicy.*;

public final class StageProbeProvider extends WorkingFactProposalProvider {
    private WorkingFactReviewInbox queue;
    private static volatile StageProbeProvider instance;
    static WorkingFactReviewInbox offered() {
        var ready=instance;
        return ready==null?null:ready.queue;
    }
    private final String M02="org.glukopapa.v4.lite.m02",M03="org.glukopapa.v4.lite.m03";
    @Override public boolean onCreate() {
        var context=getContext();
        if(context==null || !context.getPackageName().equals("org.glukopapa.v4.lite.core.factstageprobe")) return false;
        var ledger=new CoreFactLedger(context);ledger.initializeProfile("probe");
        queue=new WorkingFactReviewInbox(new ConfirmedFactWriter(ledger),Instant::now,SystemClock::elapsedRealtime);
        instance=this;
        return true;
    }
    @Override WorkingFactReviewInbox inbox() { return queue; }
    @Override WorkingIpcGate.RegistryStore registry() {
        var meal=new Registry(org.glukopapa.v4.lite.security.AccessPolicy.Module.M02,M02,StageProbePins.M02,
            Domain.WORK,1,1,true,"probe",Set.of(Port.SUBMIT_MEAL_FACT));
        var injection=new Registry(org.glukopapa.v4.lite.security.AccessPolicy.Module.M03,M03,StageProbePins.M03,
            Domain.WORK,1,1,true,"probe",Set.of(Port.SUBMIT_INJECTION_FACT));
        return pkg->switch(pkg) { case "org.glukopapa.v4.lite.m02" -> meal; case "org.glukopapa.v4.lite.m03" -> injection; default -> null; };
    }
    @Override DeferredFactAuthorization.OwnerState ownerState() {
        return role->new DeferredFactAuthorization.Active("probe",0,1);
    }
}
