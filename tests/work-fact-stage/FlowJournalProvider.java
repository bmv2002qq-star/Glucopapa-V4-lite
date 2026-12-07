package org.glukopapa.v4.lite.working;

import java.util.Set;
import static org.glukopapa.v4.lite.security.AccessPolicy.*;

public final class FlowJournalProvider extends WorkingJournalContentPort {
    private WorkingJournalPort reader;
    @Override public boolean onCreate() {
        var c=getContext();
        if(c==null || !c.getPackageName().equals("org.glukopapa.v4.lite.core.factstageprobe")) return false;
        var ledger=new CoreFactLedger(c);
        var m01=new Registry(org.glukopapa.v4.lite.security.AccessPolicy.Module.M01,"org.glukopapa.v4.lite.m01",
            FlowJournalPin.SHA,Domain.WORK,1,1,true,"probe",Set.of(Port.READ_PAGE));
        reader=WorkingJournalPort.forBinder(c,p->m01.packageName().equals(p)?m01:null,()->{
            var h=ledger.head("probe");
            return h==null?null:new WorkingJournalReader.ReadScope("probe",h.epoch());
        },new WorkingJournalReader(ledger));
        return true;
    }
    @Override WorkingJournalPort journal() { return reader; }
}
