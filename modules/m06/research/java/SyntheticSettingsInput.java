package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import java.util.Optional;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

/** Immutable synthetic settings metadata. Does not read settings or hold therapeutic parameters. */
public final class SyntheticSettingsInput {
    private SyntheticSettingsInput(){}
    public enum Kind { FIXTURE_CONFIRMED, FIXTURE_DRAFT }
    public record Version(String fixtureId,long revision,String policy,Kind kind,Instant starts,Instant ends){}
    public record Pin(Snapshot snapshot,Version version,String evidence,Instant deadline){}
    public record Offered(Snapshot snapshot,Version version){}
    public static Optional<SyntheticCalcContract.TaggedInput> prepare(Pin pin,Offered offered){
        if(pin==null||offered==null||pin.snapshot()==null||pin.snapshot().scope()!=Scope.FIXTURE
           ||!pin.snapshot().equals(offered.snapshot())||pin.version()==null||!pin.version().equals(offered.version()))
            return Optional.empty();
        var s=pin.snapshot();var v=pin.version();var captured=s.captured();
        if(captured==null||v.fixtureId()==null||!v.fixtureId().equals(s.fixtureId())
           ||v.revision()<=0||v.revision()!=s.settingsRevision()||v.kind()!=Kind.FIXTURE_CONFIRMED
           ||v.policy()==null||!v.policy().matches("[A-Za-z0-9._-]{1,80}")
           ||pin.evidence()==null||!pin.evidence().matches("[A-Za-z0-9._-]{1,80}")
           ||v.starts()==null||v.ends()==null||pin.deadline()==null||captured.isBefore(v.starts())
           ||!captured.isBefore(v.ends())||!captured.isBefore(pin.deadline()))return Optional.empty();
        var end=v.ends().isBefore(pin.deadline())?v.ends():pin.deadline();
        return Optional.of(new SyntheticCalcContract.TaggedInput(new Input(
            Role.SETTINGS,s,Shape.PREPARED,State.READY,pin.evidence(),end,null),SyntheticCalcContract.Unit.SETTINGS_VERSION));
    }
}
