package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

public final class SyntheticInputGateTest {
    private static final Instant START = Instant.parse("2000-01-01T00:00:00Z");
    private static final Instant NOW = START.plusSeconds(3);
    private static final Instant END = START.plusSeconds(5);
    private static final String DIGEST = "a".repeat(64);
    private static final Snapshot FIX = new Snapshot(Scope.FIXTURE, "invented", 1, 10, 3, DIGEST, START);
    private static final List<Pin> PINS = List.of(new Pin(Role.MEAL, "plate", null, Shape.PREPARED),
            new Pin(Role.CGM, "sensor", null, Shape.PREPARED), new Pin(Role.SETTINGS, "settings", null, Shape.PREPARED),
            new Pin(Role.COB, "cob", "cob-v1", Shape.RANGE), new Pin(Role.IOB, "iob", "iob-v2", Shape.POINT));
    private static final Expected EXPECTED = new Expected(FIX, NOW, END, PINS);
    private static int checked;

    private static ResultStamp.Metadata result(ResultStamp.Model model, ResultStamp.Scope scope,
            ResultStamp.Status status, String version, String evidence, String digest) {
        return new ResultStamp.Metadata(model, scope, status, "invented", version, digest, 10, 1, 3,
                START.toString(), END.toString(), evidence);
    }
    private static final ResultStamp.Metadata COB = result(ResultStamp.Model.COB, ResultStamp.Scope.TEST,
            ResultStamp.Status.MODEL_ESTIMATE, "cob-v1", "cob", DIGEST);
    private static final ResultStamp.Metadata IOB = result(ResultStamp.Model.IOB, ResultStamp.Scope.TEST,
            ResultStamp.Status.MODEL_ESTIMATE, "iob-v2", "iob", DIGEST);
    private static final List<Input> FULL = List.of(
            new Input(Role.MEAL, FIX, Shape.PREPARED, State.READY, "plate", END, null),
            new Input(Role.CGM, FIX, Shape.PREPARED, State.READY, "sensor", END, null),
            new Input(Role.SETTINGS, FIX, Shape.PREPARED, State.READY, "settings", END, null),
            new Input(Role.COB, FIX, Shape.RANGE, State.READY, "cob", END, COB),
            new Input(Role.IOB, FIX, Shape.POINT, State.READY, "iob", END, IOB));

    private static List<Input> replace(int at, Input i) {
        var b = new ArrayList<>(FULL); b.set(at, i); return b;
    }
    private static void want(Expected e, List<Input> in, Decision d) {
        if (check(e, in) != d) throw new AssertionError("Case " + checked + " expected " + d + ", got " + check(e, in));
        checked++;
    }
    private static void modelCheck(ResultStamp.Metadata m, Decision d) {
        want(EXPECTED, replace(3, new Input(Role.COB, FIX, Shape.RANGE, State.READY, "cob", END, m)), d);
    }
    public static void main(String[] args) {
        for (int mask = 0; mask < 32; mask++) {
            var subset = new ArrayList<Input>();
            for (int j = 0; j < 5; j++) if ((mask & (1 << j)) != 0) subset.add(FULL.get(j));
            want(EXPECTED, subset, mask == 31 ? Decision.READY_FOR_FIXTURE : Decision.REFUSE_MISSING);
        }
        for (int n = 0; n < FULL.size(); n++) {
            var i = FULL.get(n);
            want(EXPECTED, replace(n, new Input(i.role(), FIX, i.shape(), State.UNKNOWN, i.evidence(), END, i.model())),
                    Decision.REFUSE_MISSING);
        }
        want(EXPECTED, replace(4, FULL.get(3)), Decision.REFUSE_DUPLICATE);
        for (var s : List.of(new Snapshot(Scope.WORK, "invented", 1, 10, 3, DIGEST, START),
                new Snapshot(Scope.FIXTURE, "other", 1, 10, 3, DIGEST, START),
                new Snapshot(Scope.FIXTURE, "invented", 2, 10, 3, DIGEST, START),
                new Snapshot(Scope.FIXTURE, "invented", 1, 9, 3, DIGEST, START),
                new Snapshot(Scope.FIXTURE, "invented", 1, 10, 2, DIGEST, START))) {
            want(EXPECTED, replace(1, new Input(Role.CGM, s, Shape.PREPARED, State.READY, "sensor", END, null)),
                    s.scope() == Scope.WORK ? Decision.REFUSE_SCOPE : Decision.REFUSE_SNAPSHOT);
        }
        want(EXPECTED, replace(3, new Input(Role.COB, FIX, Shape.POINT, State.READY, "cob", END, COB)),
                Decision.REFUSE_SHAPE);
        want(EXPECTED, replace(1, new Input(Role.CGM, FIX, Shape.PREPARED, State.READY, "sensor", NOW, null)),
                Decision.REFUSE_STALE);
        want(EXPECTED, replace(2, new Input(Role.SETTINGS, FIX, Shape.PREPARED, State.READY, "plate", END, null)),
                Decision.REFUSE_EVIDENCE);
        modelCheck(IOB, Decision.REFUSE_SCOPE);
        modelCheck(null, Decision.REFUSE_MISSING);
        modelCheck(result(ResultStamp.Model.COB, ResultStamp.Scope.RESEARCH, ResultStamp.Status.MODEL_ESTIMATE,
                "cob-v1", "cob", DIGEST), Decision.REFUSE_SCOPE);
        modelCheck(result(ResultStamp.Model.COB, ResultStamp.Scope.TEST, ResultStamp.Status.UNKNOWN,
                "cob-v1", "cob", DIGEST), Decision.REFUSE_MISSING);
        modelCheck(result(ResultStamp.Model.COB, ResultStamp.Scope.TEST, ResultStamp.Status.MODEL_ESTIMATE,
                "cob-v2", "cob", DIGEST), Decision.REFUSE_STALE);
        modelCheck(result(ResultStamp.Model.COB, ResultStamp.Scope.TEST, ResultStamp.Status.MODEL_ESTIMATE,
                "cob-v1", "wrong", DIGEST), Decision.REFUSE_EVIDENCE);
        modelCheck(result(ResultStamp.Model.COB, ResultStamp.Scope.TEST, ResultStamp.Status.MODEL_ESTIMATE,
                "cob-v1", "cob", "b".repeat(64)), Decision.REFUSE_STALE);
        want(new Expected(FIX, END, END, PINS), FULL, Decision.REFUSE_STALE);
        want(new Expected(FIX, END.plusSeconds(1), END, PINS), FULL, Decision.REFUSE_STALE);
        want(new Expected(FIX, NOW, null, PINS), FULL, Decision.REFUSE_STALE);
        want(new Expected(FIX, START, START, PINS), FULL, Decision.REFUSE_STALE);
        want(new Expected(FIX, START, START.minusSeconds(1), PINS), FULL, Decision.REFUSE_STALE);
        want(new Expected(FIX, END.minusNanos(1), END, PINS), FULL, Decision.READY_FOR_FIXTURE);
        want(EXPECTED, replace(0, new Input(Role.MEAL, FIX, Shape.PREPARED, State.READY, "plate",
                END.plusSeconds(1), null)), Decision.REFUSE_STALE);
        Instant beyond = END.plusSeconds(1);
        var newer = new ResultStamp.Metadata(ResultStamp.Model.COB, ResultStamp.Scope.TEST,
                ResultStamp.Status.MODEL_ESTIMATE, "invented", "cob-v1", DIGEST, 10, 1, 3,
                START.toString(), beyond.toString(), "cob");
        want(EXPECTED, replace(3, new Input(Role.COB, FIX, Shape.RANGE, State.READY, "cob",
                beyond, newer)), Decision.REFUSE_STALE);
        var mutablePins = new ArrayList<>(PINS);
        var pinnedBeforeRead = new Expected(FIX, NOW, END, mutablePins);
        mutablePins.set(1, new Pin(Role.CGM, "later-sensor", null, Shape.PREPARED));
        want(pinnedBeforeRead, FULL, Decision.READY_FOR_FIXTURE);
        want(pinnedBeforeRead, replace(1, new Input(Role.CGM, FIX, Shape.PREPARED, State.READY,
                "later-sensor", END, null)), Decision.REFUSE_EVIDENCE);
        try {
            pinnedBeforeRead.pins().set(1, mutablePins.get(1));
            throw new AssertionError("Reference pins must not be mutable");
        } catch (UnsupportedOperationException expected) { /* report remains a closed snapshot */ }

        var duplicateEvidence = new ArrayList<>(PINS);
        duplicateEvidence.set(1, new Pin(Role.CGM, "plate", null, Shape.PREPARED));
        want(new Expected(FIX, NOW, END, duplicateEvidence),
            replace(1, new Input(Role.CGM, FIX, Shape.PREPARED, State.READY, "plate", END, null)),
            Decision.REFUSE_EVIDENCE);
        duplicateEvidence.set(1, null);
        want(new Expected(FIX, NOW, END, duplicateEvidence), FULL, Decision.REFUSE_EVIDENCE);
        want(new Expected(FIX, NOW, END, PINS.subList(0, 4)), FULL, Decision.REFUSE_EVIDENCE);
        System.out.println("PASS " + checked + " synthetic M06 cases, including frozen reference and duplicate-evidence refusal (no numerical output)");
    }
}
