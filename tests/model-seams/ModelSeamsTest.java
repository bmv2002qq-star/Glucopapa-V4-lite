package org.glukopapa.v4.lite.research.calc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.research.cob.SyntheticResidual;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

/** Composes only host fixtures. The positive IOB sentinel is not produced by M05. */
public final class ModelSeamsTest {
    private static final Instant CUT = Instant.parse("2000-01-01T00:00:00Z");
    private static final Instant END = CUT.plusSeconds(3);
    private static final String DIGEST = "a".repeat(64);
    private static final Snapshot CUT_ID = new Snapshot(Scope.FIXTURE, "bridge", 4, 10, 7, DIGEST, CUT);
    private static final ResultStamp.Metadata IOB_CONTROL = model(ResultStamp.Model.IOB, "control-v1", "iob-control", CUT_ID);
    private static final Expected EXPECTED = new Expected(CUT_ID, CUT.plusSeconds(1), END, List.of(
            new Pin(Role.MEAL, "meal", null, Shape.PREPARED), new Pin(Role.CGM, "sensor", null, Shape.PREPARED),
            new Pin(Role.SETTINGS, "policy", null, Shape.PREPARED), new Pin(Role.COB, "residual", "range-v1", Shape.RANGE),
            new Pin(Role.IOB, "iob-control", "control-v1", Shape.POINT)));

    private static ResultStamp.Metadata model(ResultStamp.Model type, String version, String key, Snapshot cut) {
        return new ResultStamp.Metadata(type, ResultStamp.Scope.TEST, ResultStamp.Status.MODEL_ESTIMATE,
                cut.fixtureId(), version, cut.inputDigest(), cut.revision(), cut.epoch(), cut.settingsRevision(),
                cut.captured().toString(), END.toString(), key);
    }

    private static Input prepared(Role role, String key) {
        return new Input(role, CUT_ID, Shape.PREPARED, State.READY, key, END, null);
    }

    private static Input residual(boolean complete, Snapshot provenance, Snapshot supplied) {
        var curve = new SyntheticResidual.Curve("range-v1", SyntheticResidual.Shape.RANGE,
                List.of(new SyntheticResidual.Band(100_000, 600_000), new SyntheticResidual.Band(0, 0)));
        var result = SyntheticResidual.evaluate(curve, new SyntheticResidual.Batch(1, 4, complete,
                List.of(new SyntheticResidual.Row("invented", 3, BigDecimal.TEN))));
        boolean ready = result.status() == SyntheticResidual.Status.RANGE;
        return new Input(Role.COB, supplied, Shape.RANGE, ready ? State.READY : State.UNKNOWN, "residual", END,
                ready ? model(ResultStamp.Model.COB, result.curveVersion(), "residual", provenance) : null);
    }

    private static void expect(Input cob, ResultStamp.Metadata iob, Decision expected) {
        var found = check(EXPECTED, List.of(prepared(Role.MEAL, "meal"), prepared(Role.CGM, "sensor"),
                prepared(Role.SETTINGS, "policy"), cob,
                new Input(Role.IOB, CUT_ID, Shape.POINT, iob == null ? State.UNKNOWN : State.READY,
                        "iob-control", END, iob)));
        if (found != expected) throw new AssertionError("Expected " + expected + ", got " + found);
    }

    private static void wantHistory(Snapshot s, SyntheticHistory.Expectation expected, SyntheticHistory.Batch batch,
                                    SyntheticIobAvailability.Reason want) {
        var found = SyntheticIobAvailability.inspect(s, expected, batch);
        if (found != want) throw new AssertionError("Expected " + want + ", got " + found);
    }

    public static void main(String[] args) {
        Input good = residual(true, CUT_ID, CUT_ID);
        expect(good, IOB_CONTROL, Decision.READY_FOR_FIXTURE);
        expect(residual(false, CUT_ID, CUT_ID), IOB_CONTROL, Decision.REFUSE_MISSING);
        var older = new Snapshot(Scope.FIXTURE, "bridge", 3, 10, 7, DIGEST, CUT);
        expect(residual(true, older, older), IOB_CONTROL, Decision.REFUSE_SNAPSHOT);
        expect(residual(true, older, CUT_ID), IOB_CONTROL, Decision.REFUSE_STALE);
        var later = new Snapshot(Scope.FIXTURE, "bridge", 4, 10, 7, DIGEST, CUT.plusSeconds(1));
        expect(residual(true, later, CUT_ID), IOB_CONTROL, Decision.REFUSE_STALE);
        var history = new SyntheticHistory.Stamp(SyntheticHistory.Scope.SYNTHETIC, "bridge", 4, 10, 7,
                CUT.minusSeconds(10), CUT);
        var expected = new SyntheticHistory.Expectation(history, "invented-v1");
        var empty = new SyntheticHistory.Batch(history, true, List.of());
        var head = new SyntheticHistory.Head("fixture-fast", 1, 8, CUT.minusSeconds(2), CUT.minusSeconds(1),
                SyntheticHistory.Kind.RAPID, SyntheticHistory.State.CONFIRMED, "invented-v1",
                "fixture-q", BigDecimal.ONE);
        var complete = new SyntheticHistory.Batch(history, true, List.of(head));
        if (SyntheticHistory.select(expected, complete).eligible().size() != 1)
            throw new AssertionError("Fixture must exercise non-empty verified history");
        wantHistory(CUT_ID, expected, empty, SyntheticIobAvailability.Reason.MODEL_UNAVAILABLE);
        wantHistory(CUT_ID, expected, complete, SyntheticIobAvailability.Reason.MODEL_UNAVAILABLE);
        wantHistory(CUT_ID, expected, new SyntheticHistory.Batch(history, false, List.of(head)),
                SyntheticIobAvailability.Reason.HISTORY_UNAVAILABLE);
        wantHistory(CUT_ID, expected, null, SyntheticIobAvailability.Reason.HISTORY_UNAVAILABLE);
        wantHistory(older, expected, complete, SyntheticIobAvailability.Reason.SNAPSHOT_MISMATCH);
        var prev = new SyntheticHistory.Stamp(SyntheticHistory.Scope.SYNTHETIC, "bridge", 4, 9, 7,
                CUT.minusSeconds(10), CUT);
        wantHistory(CUT_ID, expected, new SyntheticHistory.Batch(prev, true, List.of()),
                SyntheticIobAvailability.Reason.SNAPSHOT_MISMATCH);
        var work = new Snapshot(Scope.WORK, "bridge", 4, 10, 7, DIGEST, CUT);
        wantHistory(work, expected, complete, SyntheticIobAvailability.Reason.SNAPSHOT_MISMATCH);
        expect(good, null, Decision.REFUSE_MISSING);
        System.out.println("PASS 13 synthetic seam cases; available history does not supply IOB");
    }
}
