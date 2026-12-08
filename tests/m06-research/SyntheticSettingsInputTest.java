package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate.Snapshot;
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate.Scope;
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate.Role;
import static org.glukopapa.v4.lite.research.calc.SyntheticSettingsInput.*;

final class SyntheticSettingsInputTest {
    private static final Instant CUT=Instant.parse("2000-01-01T00:00:00Z"), END=CUT.plusSeconds(10);
    private static final Snapshot S=new Snapshot(Scope.FIXTURE,"fixture",1,4,2,"a".repeat(64),CUT);
    private static Version version(long rev,Kind kind,Instant start,Instant end){
        return new Version(S.fixtureId(),rev,"test-policy",kind,start,end);
    }
    private static Pin pin(Version v){return new Pin(S,v,"test-settings",END);}
    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    private static void reject(Version v){require(prepare(pin(v),new Offered(S,v)).isEmpty());}
    public static void main(String[] args){
        var v=version(2,Kind.FIXTURE_CONFIRMED,CUT,END.plusSeconds(1));
        var ready=prepare(pin(v),new Offered(S,v)).orElseThrow();
        require(ready.input().role()==Role.SETTINGS&&ready.input().expires().equals(END)
            &&ready.unit()==SyntheticCalcContract.Unit.SETTINGS_VERSION);
        var shortV=version(2,Kind.FIXTURE_CONFIRMED,CUT,END.minusSeconds(1));
        require(prepare(pin(shortV),new Offered(S,shortV)).orElseThrow().input().expires().equals(shortV.ends()));
        require(prepare(pin(v),new Offered(S,shortV)).isEmpty());
        var prior=version(1,Kind.FIXTURE_CONFIRMED,CUT,END);
        reject(prior);require(prepare(pin(v),new Offered(S,prior)).isEmpty());
        reject(version(2,Kind.FIXTURE_DRAFT,CUT,END));
        reject(version(2,Kind.FIXTURE_CONFIRMED,CUT.plusNanos(1),END));
        reject(version(2,Kind.FIXTURE_CONFIRMED,CUT.minusSeconds(1),CUT));
        reject(new Version("other",2,v.policy(),v.kind(),v.starts(),v.ends()));
        var work=new Snapshot(Scope.WORK,S.fixtureId(),S.epoch(),S.revision(),S.settingsRevision(),S.inputDigest(),CUT);
        require(prepare(new Pin(work,v,"test-settings",END),new Offered(work,v)).isEmpty());
        System.out.println("PASS 10 synthetic settings cases: version, profile, confirmation, effective dates and fixture scope");
    }
}
