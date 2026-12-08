package org.glukopapa.v4.lite.research.calc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.research.cob.SyntheticResidual;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;
import org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission;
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

    private static void pinnedHistoryScenarios() {
        var snap = new Snapshot(Scope.FIXTURE,"qa-bridge",4,10,7,DIGEST,CUT);
        var stamp = new SyntheticHistory.Stamp(SyntheticHistory.Scope.SYNTHETIC,snap.fixtureId(),4,10,7,CUT.minusSeconds(10),CUT);
        var cut = new SyntheticHistoryAdmission.Cut(stamp,DIGEST,"invented-v1","parameters-v1",END);
        var confirmed = new SyntheticHistory.Head("fixture-fast",2,9,CUT.minusSeconds(2),CUT.minusSeconds(1),
                SyntheticHistory.Kind.RAPID,SyntheticHistory.State.CONFIRMED,"invented-v1","fixture-q",BigDecimal.ONE);
        var prior = new SyntheticHistory.Head("fixture-fast",1,8,confirmed.occurred(),confirmed.confirmed(),
                confirmed.kind(),confirmed.state(),confirmed.model(),confirmed.unit(),confirmed.amount());
        var pins = new SyntheticHistoryAdmission.Pinned(cut,true,List.of(confirmed));
        var good = new SyntheticHistoryAdmission.Offered(cut,true,List.of(confirmed));
        var otherDigest="b".repeat(64);
        var wrongScope=new Snapshot(Scope.FIXTURE,snap.fixtureId(),4,10,7,otherDigest,CUT);
        var work=new Snapshot(Scope.WORK,snap.fixtureId(),4,10,7,DIGEST,CUT);
        var differentCut=new SyntheticHistoryAdmission.Cut(stamp,otherDigest,cut.model(),cut.parameters(),END);
        var differentModel=new SyntheticHistoryAdmission.Cut(stamp,DIGEST,"other-model",cut.parameters(),END);
        var differentParameters=new SyntheticHistoryAdmission.Cut(stamp,DIGEST,cut.model(),"other-parameters",END);
        var mismatch=SyntheticIobAvailability.Reason.SNAPSHOT_MISMATCH;
        var missing=SyntheticIobAvailability.Reason.HISTORY_UNAVAILABLE;
        var invalid=SyntheticIobAvailability.Reason.INVALID_HISTORY;
        var stale=SyntheticIobAvailability.Reason.STALE_HISTORY;
        var model=SyntheticIobAvailability.Reason.MODEL_UNAVAILABLE;
        var now=CUT.plusSeconds(1);
        checkPinned(snap,pins,good,now,model);
        checkPinned(snap,new SyntheticHistoryAdmission.Pinned(cut,true,List.of()),
                new SyntheticHistoryAdmission.Offered(cut,true,List.of()),now,model);
        checkPinned(wrongScope,pins,good,now,mismatch);
        checkPinned(work,pins,good,now,mismatch);
        checkPinned(snap,pins,new SyntheticHistoryAdmission.Offered(differentCut,true,List.of(confirmed)),now,mismatch);
        checkPinned(snap,pins,new SyntheticHistoryAdmission.Offered(differentModel,true,List.of(confirmed)),now,mismatch);
        checkPinned(snap,pins,new SyntheticHistoryAdmission.Offered(differentParameters,true,List.of(confirmed)),now,mismatch);
        checkPinned(snap,pins,new SyntheticHistoryAdmission.Offered(cut,true,List.of(prior)),now,mismatch);
        checkPinned(snap,pins,new SyntheticHistoryAdmission.Offered(cut,false,List.of(confirmed)),now,missing);
        checkPinned(snap,pins,new SyntheticHistoryAdmission.Offered(cut,true,List.of(confirmed,confirmed)),now,invalid);
        var corrected=new SyntheticHistory.Head(confirmed.id(),3,10,confirmed.occurred(),confirmed.confirmed(),
                confirmed.kind(),SyntheticHistory.State.VOIDED,null,null,null);
        var correctedPin=new SyntheticHistoryAdmission.Pinned(cut,true,List.of(corrected));
        checkPinned(snap,correctedPin,good,now,mismatch);
        checkPinned(snap,correctedPin,new SyntheticHistoryAdmission.Offered(cut,true,List.of(corrected)),now,model);
        var illegalUnit=new SyntheticHistory.Head(confirmed.id(),2,9,confirmed.occurred(),confirmed.confirmed(),
                confirmed.kind(),confirmed.state(),confirmed.model(),"foreign-units",null);
        checkPinned(snap,new SyntheticHistoryAdmission.Pinned(cut,true,List.of(illegalUnit)),
                new SyntheticHistoryAdmission.Offered(cut,true,List.of(illegalUnit)),now,invalid);
        var unknownUnit=new SyntheticHistory.Head(confirmed.id(),2,9,confirmed.occurred(),confirmed.confirmed(),
                confirmed.kind(),confirmed.state(),confirmed.model(),null,null);
        checkPinned(snap,new SyntheticHistoryAdmission.Pinned(cut,true,List.of(unknownUnit)),
                new SyntheticHistoryAdmission.Offered(cut,true,List.of(unknownUnit)),now,missing);
        checkPinned(snap,pins,good,END,stale);
        checkPinned(snap,pins,good,CUT.minusNanos(1),stale);
    }

    private static void checkPinned(Snapshot snap, SyntheticHistoryAdmission.Pinned pinned,
                                    SyntheticHistoryAdmission.Offered offered, Instant now,
                                    SyntheticIobAvailability.Reason expected){
        var actual=SyntheticIobAvailability.inspectPinned(snap,pinned,offered,now);
        if(actual!=expected)throw new AssertionError("Expected pinned history "+expected+", got "+actual);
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
        pinnedHistoryScenarios();
        System.out.println("PASS 29 synthetic seam cases; corrected, partial or foreign-unit history supplies no IOB");
    }
}
