package org.glukopapa.v4.lite.research.calc;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

/** Fixture-only CGM gate. No transport, conversion for the M06 port, or exported measurement. */
public final class SyntheticCgmInput {
    private SyntheticCgmInput(){}
    public record Pin(Snapshot snapshot,CgmIntake.Source source,CgmIntake.Raw raw,
                      Instant received,Duration maximumAge,Instant deadline,String evidence){}
    public record Offered(Snapshot snapshot,CgmIntake.Source source,CgmIntake.Raw raw,Instant received){}

    public static Optional<SyntheticCalcContract.TaggedInput> prepare(Pin pin,Offered offered){
        if(pin==null||offered==null||pin.snapshot()==null||pin.snapshot().scope()!=Scope.FIXTURE
            ||pin.snapshot().captured()==null||!pin.snapshot().equals(offered.snapshot())
            ||pin.source()==null||!pin.source().equals(offered.source())
            ||!pin.source().profile().equals(pin.snapshot().fixtureId())
            ||pin.raw()==null||!pin.raw().equals(offered.raw())
            ||pin.received()==null||!pin.received().equals(offered.received())
            ||pin.maximumAge()==null||pin.maximumAge().isZero()||pin.maximumAge().isNegative()
            ||pin.deadline()==null||!pin.snapshot().captured().isBefore(pin.deadline())
            ||pin.evidence()==null||!pin.evidence().matches("[A-Za-z0-9._-]{1,80}"))return Optional.empty();
        if(pin.raw().unit()==CgmIntake.Unit.UNKNOWN)return Optional.empty();
        var unit=pin.raw().unit()==CgmIntake.Unit.MG_DL ? SyntheticCalcContract.Unit.GLUCOSE_MG_DL
            : SyntheticCalcContract.Unit.GLUCOSE_MMOL_L;
        var state=State.UNKNOWN;
        if(pin.raw().unit()==CgmIntake.Unit.MMOL_L){
            var row=new CgmIntake(Duration.ZERO).normalize(pin.source(),pin.raw(),pin.received());
            if(CgmIntake.freshness(row,pin.snapshot().captured(),pin.maximumAge())==CgmIntake.Freshness.FRESH)
                state=State.READY;
        }
        // Known mmol/L samples also expire when freshness expires, even before fixture end.
        var expires=pin.deadline();
        if(state==State.READY){
            // Compare durations before adding to the instant. The earlier fixture
            // deadline wins even if the configured age extends beyond Instant.MAX.
            var latestBeforeDeadline=Duration.between(pin.raw().measured(),expires.minusNanos(1));
            if(pin.maximumAge().compareTo(latestBeforeDeadline)<0)
                expires=pin.raw().measured().plus(pin.maximumAge()).plusNanos(1);
        }
        return Optional.of(new SyntheticCalcContract.TaggedInput(new Input(
            Role.CGM,pin.snapshot(),Shape.PREPARED,state,pin.evidence(),expires,null),unit));
    }
}
