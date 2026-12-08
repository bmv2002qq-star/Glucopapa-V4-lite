import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

/** Unitless fixture M04 -> M06 metadata only; no value, therapy, or Android access. */
final class SyntheticCobInput {
    private SyntheticCobInput() {}
    record Pin(Snapshot snapshot, SyntheticSnapshotResidual.Expected expected, String evidence) {}

    /** Pin is from the independent host fixture, never derived from offered. */
    static Optional<Input> prepare(Pin pin, SyntheticSnapshotResidual.Submitted offered, Instant now) {
        if (pin == null || pin.snapshot() == null || pin.expected() == null || pin.expected().cut() == null
                || pin.evidence() == null || !pin.evidence().matches("[A-Za-z0-9._-]{1,80}")) return Optional.empty();
        var s = pin.snapshot();
        var c = pin.expected().cut();
        if (s.scope() != Scope.FIXTURE || !Objects.equals(s.fixtureId(), c.fixture())
                || !Objects.equals(s.inputDigest(), c.digest()) || s.epoch() != c.restoreEpoch()
                || s.revision() != c.inputRevision() || s.settingsRevision() != c.settingsRevision()
                || !Objects.equals(s.captured(), c.asOf())) return Optional.empty();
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
        return Optional.of(new Input(Role.COB, s, shape, State.READY, pin.evidence(), c.validUntil(), metadata));
    }
}
