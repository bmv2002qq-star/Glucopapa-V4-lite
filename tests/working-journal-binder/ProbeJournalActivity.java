package org.glukopapa.v4.lite.m01;

import java.time.LocalDate;
import java.time.ZoneId;

public final class ProbeJournalActivity extends WorkingJournalActivity {
    @Override Pairing pairing() {
        if(!"org.glukopapa.v4.lite.m01".equals(getPackageName())) return null;
        return new Pairing(new WorkingJournalClient.Endpoint("org.glukopapa.v4.lite.core.portprobe.journal",
            "org.glukopapa.v4.lite.core.portprobe", ProbeServerPin.SHA),"probe");
    }
    @Override LocalDate initialDay() { return LocalDate.of(2026,1,1); }
    @Override ZoneId displayZone() { return ZoneId.of("UTC"); }
    @Override int pageSize() { return ProbeServerPin.LARGE?30:ProbeServerPin.RANGE?10:1; }
}
