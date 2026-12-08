package org.glukopapa.v4.lite.research.calc;

import java.util.Objects;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;

/** Host-only refusal status. Validated history is not a model result and never enters M06 as READY. */
final class SyntheticIobAvailability {
    private SyntheticIobAvailability() {}
    enum Reason { HISTORY_UNAVAILABLE, SNAPSHOT_MISMATCH, MODEL_UNAVAILABLE }

    static Reason inspect(SyntheticInputGate.Snapshot scope, SyntheticHistory.Expectation expected,
                          SyntheticHistory.Batch received) {
        if (scope == null || scope.scope() != SyntheticInputGate.Scope.FIXTURE
                || expected == null || expected.stamp() == null) return Reason.SNAPSHOT_MISMATCH;
        var stamp = expected.stamp();
        if (stamp.scope() != SyntheticHistory.Scope.SYNTHETIC
                || !Objects.equals(scope.fixtureId(), stamp.profile()) || scope.epoch() != stamp.epoch()
                || scope.revision() != stamp.revision() || scope.settingsRevision() != stamp.settingsRevision()
                || !Objects.equals(scope.captured(), stamp.asOf())) return Reason.SNAPSHOT_MISMATCH;
        // History has no comparable input digest and the model is not implemented.
        // Do not synthesize evidence, metadata, or a numerical value even for complete history.
        return switch (SyntheticHistory.select(expected, received).status()) {
            case READY -> Reason.MODEL_UNAVAILABLE;
            case STALE_SNAPSHOT -> Reason.SNAPSHOT_MISMATCH;
            default -> Reason.HISTORY_UNAVAILABLE;
        };
    }
}
