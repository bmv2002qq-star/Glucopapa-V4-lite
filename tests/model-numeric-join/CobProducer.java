package org.glukopapa.v4.lite.research.cobnumeric;

import java.util.List;
import java.time.Instant;
import org.glukopapa.v4.lite.research.join.JoinTypes.*;
import static org.glukopapa.v4.lite.research.cobnumeric.FixtureCob.*;

public final class CobProducer {
    public static Signal run(Cut cut,boolean covered,boolean loop,Instant now){
        var scope=cut.scope().equals("FIXTURE")?Scope.FIXTURE:Scope.WORK;
        var snap=new Snapshot(scope,cut.id(),cut.epoch(),cut.revision(),cut.settings(),cut.digest(),cut.at(),cut.end());
        var m=loop?CobCurves.Model.LOOP_STATIC:CobCurves.Model.GAMMA;
        var d=new DurationRange(30,53,84,"qa-parameters");
        var meals=List.of(new Meal("qa-a","qa-event-a",1,cut.at().minusSeconds(37),Unit.FIXTURE_GRAMS,11,d),
            new Meal("qa-b","qa-event-b",2,cut.at().minusSeconds(595),Unit.FIXTURE_GRAMS,22,d));
        var r=assess(new Evidence(snap,covered,meals,m),new Offered(snap,meals),now);
        if(r.reason()!=Reason.VERIFIED_SYNTHETIC)return null;
        var s=r.snapshot();
        return new Signal(Role.COB,new Cut(s.scope().name(),s.id(),s.epoch(),s.revision(),s.settingsRevision(),
            s.digest(),s.at(),s.expires()),"fixture-cob-"+r.model().name(),d.version(),Units.FIXTURE_GRAMS,
            r.remaining().low(),r.remaining().center(),r.remaining().high());
    }
}
