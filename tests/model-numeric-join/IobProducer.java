package org.glukopapa.v4.lite.research.iobnumeric;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import org.glukopapa.v4.lite.research.join.JoinTypes.*;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;
import org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.Kind;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.State;
import static org.glukopapa.v4.lite.research.iobnumeric.FixtureIob.*;

public final class IobProducer {
    public static Signal runCore(ModelRows data,Instant now){
        return apply(data.cut(),data.covered(),data.shots(),now);
    }
    public static Signal run(Cut c,boolean covered,Instant now){
        var t=c.at().minusSeconds(85);var tt=c.at().minusSeconds(201);
        return apply(c,covered,List.of(new ShotRow("qa-i1",1,c.revision(),t,t,false,BigDecimal.ONE),
            new ShotRow("qa-i2",2,c.revision(),tt,tt,false,new BigDecimal("0.25"))),now);
    }
    private static Signal apply(Cut c,boolean covered,List<ShotRow> shots,Instant now){
        var p=new Parameters("qa-parameters",360,75);
        var scope=c.scope().equals("FIXTURE")?SyntheticHistory.Scope.SYNTHETIC:SyntheticHistory.Scope.WORK;
        var s=new SyntheticHistory.Stamp(scope,c.id(),c.epoch(),c.revision(),c.settings(),c.at().minusSeconds(21600),c.at());
        var cut=new SyntheticHistoryAdmission.Cut(s,c.digest(),MODEL,p.version(),c.end());
        var rows=shots.stream().map(i->new SyntheticHistory.Head(i.id(),i.version(),i.recordedRevision(),i.at(),i.confirmed(),
            i.basal()?Kind.BASAL:Kind.RAPID,State.CONFIRMED,MODEL,UNIT,i.fixtureQuanta())).toList();
        var r=estimate(new Pin(new SyntheticHistoryAdmission.Pinned(cut,covered,rows),p),
            new SyntheticHistoryAdmission.Offered(cut,covered,rows),now);
        if(r.status()!=Status.ESTIMATE)return null;
        var actual=r.cut();var a=actual.stamp();
        return new Signal(Role.IOB,new Cut("FIXTURE",a.profile(),a.epoch(),a.revision(),a.settingsRevision(),
            actual.snapshotDigest(),a.asOf(),actual.validUntil()),r.model(),r.parameters(),Units.FIXTURE_QUANTA,
            null,r.remaining(),null);
    }
}
