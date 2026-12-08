package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;
import org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission;
import org.glukopapa.v4.lite.research.iob.SyntheticIobContract;

/** Fixture-only refusal status. Validated history is not a model result and never enters M06 as READY. */
public final class SyntheticIobAvailability {
    private SyntheticIobAvailability() {}
    public enum Reason { HISTORY_UNAVAILABLE, INVALID_HISTORY, SNAPSHOT_MISMATCH, STALE_HISTORY, MODEL_UNAVAILABLE }

    /** Accepts only the independently pinned host fixture inventory, never an IOB result. */
    public static Reason inspectPinned(SyntheticInputGate.Snapshot scope, SyntheticHistoryAdmission.Pinned pinned,
                                SyntheticHistoryAdmission.Offered offered, Instant now) {
        if(scope==null || scope.scope()!=SyntheticInputGate.Scope.FIXTURE || pinned==null
                || pinned.cut()==null || pinned.cut().stamp()==null)return Reason.SNAPSHOT_MISMATCH;
        var cut=pinned.cut();
        var stamp=cut.stamp();
        if(stamp.scope()!=SyntheticHistory.Scope.SYNTHETIC
                || !Objects.equals(scope.fixtureId(),stamp.profile())
                || scope.epoch()!=stamp.epoch() || scope.revision()!=stamp.revision()
                || scope.settingsRevision()!=stamp.settingsRevision()
                || !Objects.equals(scope.captured(),stamp.asOf()) || scope.inputDigest()==null
                || !scope.inputDigest().equals(cut.snapshotDigest()))return Reason.SNAPSHOT_MISMATCH;
        var pin=new SyntheticIobContract.ModelPin(cut.model(),cut.parameters());
        return switch(SyntheticIobContract.assess(pin,pinned,offered,now).reason()){
            case NO_APPROVED_MODEL -> Reason.MODEL_UNAVAILABLE;
            case SNAPSHOT_MISMATCH -> Reason.SNAPSHOT_MISMATCH;
            case STALE_HISTORY -> Reason.STALE_HISTORY;
            case INVALID_INPUT -> Reason.INVALID_HISTORY;
            default -> Reason.HISTORY_UNAVAILABLE;
        };
    }

    static Reason inspect(SyntheticInputGate.Snapshot scope, SyntheticHistory.Expectation expected,
                          SyntheticHistory.Batch received) {
        if (scope == null || scope.scope() != SyntheticInputGate.Scope.FIXTURE
                || expected == null || expected.stamp() == null) return Reason.SNAPSHOT_MISMATCH;
        var stamp = expected.stamp();
        if (stamp.scope() != SyntheticHistory.Scope.SYNTHETIC
                || !Objects.equals(scope.fixtureId(), stamp.profile()) || scope.epoch() != stamp.epoch()
                || scope.revision() != stamp.revision() || scope.settingsRevision() != stamp.settingsRevision()
                || !Objects.equals(scope.captured(), stamp.asOf())) return Reason.SNAPSHOT_MISMATCH;
        if(received==null)return Reason.HISTORY_UNAVAILABLE;
        // History has no comparable input digest and the model is not implemented.
        // Do not synthesize evidence, metadata, or a numerical value even for complete history.
        return switch (SyntheticHistory.select(expected, received).status()) {
            case READY -> Reason.MODEL_UNAVAILABLE;
            case STALE_SNAPSHOT -> Reason.SNAPSHOT_MISMATCH;
            case INVALID -> Reason.INVALID_HISTORY;
            default -> Reason.HISTORY_UNAVAILABLE;
        };
    }
}
