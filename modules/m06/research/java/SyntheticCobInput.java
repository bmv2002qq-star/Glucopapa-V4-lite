package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual;
import org.glukopapa.v4.lite.research.cob.SyntheticCobContract;
import org.glukopapa.v4.lite.research.cob.SyntheticParameterBinding;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

/** Unitless fixture M04 -> M06 metadata only; no value, therapy, or Android access. */
public final class SyntheticCobInput {
    private SyntheticCobInput() {}
    record Pin(Snapshot snapshot, SyntheticSnapshotResidual.Expected expected, String evidence) {}

    /** Pin is from the independent host fixture, never derived from offered. */
    static Optional<SyntheticCalcContract.TaggedInput> prepare(Pin pin, SyntheticSnapshotResidual.Submitted offered, Instant now) {
        if (pin == null || pin.snapshot() == null || pin.expected() == null || pin.expected().cut() == null
                || pin.evidence() == null || !pin.evidence().matches("[A-Za-z0-9._-]{1,80}")) return Optional.empty();
        var s = pin.snapshot();
        var c = pin.expected().cut();
        if (!sameSnapshot(s,c)) return Optional.empty();
        var outcome = SyntheticSnapshotResidual.evaluate(pin.expected(), offered, now);
        if (outcome.reason() != SyntheticSnapshotResidual.Reason.VERIFIED_FIXTURE) return Optional.empty();
        Shape shape = switch (outcome.status()) {
            case POINT -> Shape.POINT;
            case RANGE -> Shape.RANGE;
            case UNKNOWN -> null;
        };
        if (shape == null) return Optional.empty();
        var metadata = new ResultStamp.Metadata(ResultStamp.Model.COB, ResultStamp.Scope.TEST,
                ResultStamp.Status.MODEL_ESTIMATE, s.fixtureId(), outcome.curveVersion(), s.inputDigest(),
                s.revision(), s.epoch(), s.settingsRevision(), c.asOf().toString(), c.validUntil().toString(), pin.evidence());
        return Optional.of(unitless(new Input(Role.COB, s, shape, State.READY, pin.evidence(), c.validUntil(), metadata)));
    }

    public record BoundPin(Snapshot snapshot,SyntheticCobContract.Reference reference,
                    SyntheticParameterBinding.Coverage coverage,String evidence) {}

    public static Optional<SyntheticCalcContract.TaggedInput> prepareBound(BoundPin pin,
                   SyntheticCobContract.Submission offered,Instant now){
        if(pin==null||pin.reference()==null||pin.reference().snapshot()==null
            ||pin.evidence()==null||!pin.evidence().matches("[A-Za-z0-9._-]{1,80}"))return Optional.empty();
        var s=pin.snapshot();
        var cut=pin.reference().snapshot().cut();
        if(!sameSnapshot(s,cut))return Optional.empty();
        var bound=SyntheticParameterBinding.bind(pin.coverage(),pin.reference(),offered,now);
        if(bound.status()!=SyntheticParameterBinding.Status.BOUND_FIXTURE || bound.result()==null)return Optional.empty();
        var result=bound.result();
        var shape=switch(result.meaning()){
            case POINT_FIXTURE -> Shape.POINT;
            case RANGE_FIXTURE -> Shape.RANGE;
            default -> null;
        };
        if(shape==null)return Optional.empty();
        var metadata=new ResultStamp.Metadata(ResultStamp.Model.COB,ResultStamp.Scope.TEST,
            ResultStamp.Status.MODEL_ESTIMATE,s.fixtureId(),result.modelVersion(),s.inputDigest(),
            s.revision(),s.epoch(),s.settingsRevision(),cut.asOf().toString(),cut.validUntil().toString(),pin.evidence());
        // Only metadata crosses; a unitless exercise cannot impersonate grams at the typed M06 boundary.
        return Optional.of(unitless(new Input(Role.COB,s,shape,State.READY,pin.evidence(),cut.validUntil(),metadata)));
    }
    private static SyntheticCalcContract.TaggedInput unitless(Input input){
        return new SyntheticCalcContract.TaggedInput(input,SyntheticCalcContract.Unit.FIXTURE_UNITLESS);
    }

    private static boolean sameSnapshot(Snapshot s,SyntheticSnapshotResidual.Cut c){
        return s!=null&&c!=null&&s.scope()==Scope.FIXTURE&&Objects.equals(s.fixtureId(),c.fixture())
            &&Objects.equals(s.inputDigest(),c.digest())&&s.epoch()==c.restoreEpoch()
            &&s.revision()==c.inputRevision()&&s.settingsRevision()==c.settingsRevision()
            &&Objects.equals(s.captured(),c.asOf());
    }
}
