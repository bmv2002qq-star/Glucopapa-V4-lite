import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.plate.PortionLedger;
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

final class SyntheticMealInputTest {
    private static final Instant CUT = Instant.parse("2000-01-01T00:00:00Z");
    private static final Instant END = CUT.plusSeconds(10);
    private static final String DIGEST = "a".repeat(64);
    private static final Snapshot SNAP = snapshot(2);
    private static final Expected EXPECTED = new Expected(SNAP, CUT.plusSeconds(1), END, List.of(
        new Pin(Role.MEAL, "meal", null, Shape.PREPARED), new Pin(Role.CGM, "sensor", null, Shape.PREPARED),
        new Pin(Role.SETTINGS, "settings", null, Shape.PREPARED), new Pin(Role.COB, "cob", "cob-fixture", Shape.RANGE),
        new Pin(Role.IOB, "iob", "iob-fixture", Shape.POINT)));
    private static int checked;

    private static Snapshot snapshot(long epoch) {
        return new Snapshot(Scope.FIXTURE, "fixture-meal", epoch, 5, 1, DIGEST, CUT);
    }
    private static PortionLedger.Portion row(String id, String carbs, String quantity) {
        var unit = PortionLedger.Unit.G;
        var label = new PortionLedger.Nutrients(carbs == null ? null : new BigDecimal(carbs), null, null, null);
        return new PortionLedger.Portion(id, new PortionLedger.Product(id, "fixture-v1", "synthetic", unit, label),
                unit, new BigDecimal(quantity));
    }
    private static PortionLedger.Plan plan(String id, PortionLedger.Portion... rows) {
        return new PortionLedger.Plan(id, List.of(rows));
    }
    private static Input model(Role role, ResultStamp.Model model, String version, String evidence, Shape shape) {
        var metadata = new ResultStamp.Metadata(model, ResultStamp.Scope.TEST, ResultStamp.Status.MODEL_ESTIMATE,
                SNAP.fixtureId(), version, SNAP.inputDigest(), SNAP.revision(), SNAP.epoch(), SNAP.settingsRevision(),
                CUT.toString(), END.toString(), evidence);
        // Invented metadata envelopes, not model values or claims about numerics.
        return new Input(role, SNAP, shape, State.READY, evidence, END, metadata);
    }
    private static Decision gate(Input meal) {
        return SyntheticInputGate.check(EXPECTED, List.of(meal,
                new Input(Role.CGM, SNAP, Shape.PREPARED, State.READY, "sensor", END, null),
                new Input(Role.SETTINGS, SNAP, Shape.PREPARED, State.READY, "settings", END, null),
                model(Role.COB, ResultStamp.Model.COB, "cob-fixture", "cob", Shape.RANGE),
                model(Role.IOB, ResultStamp.Model.IOB, "iob-fixture", "iob", Shape.POINT)));
    }
    private static SyntheticMealInput.Pin pin(PortionLedger.Plan plan) {
        return new SyntheticMealInput.Pin(SNAP, plan, "meal", END);
    }
    private static void accepts(PortionLedger.Plan p, State state, Decision decision) {
        var input = SyntheticMealInput.prepare(pin(p), new SyntheticMealInput.Offered(SNAP, p)).orElseThrow();
        if (input.state() != state || input.model() != null || gate(input) != decision)
            throw new AssertionError("Unexpected synthetic MEAL gate outcome: " + p.planId());
        checked++;
    }
    private static void refuses(SyntheticMealInput.Pin pin, Snapshot snap, PortionLedger.Plan plan) {
        if (SyntheticMealInput.prepare(pin, new SyntheticMealInput.Offered(snap, plan)).isPresent())
            throw new AssertionError("Unpinned synthetic MEAL reached the gate");
        checked++;
    }
    public static void main(String[] args) {
        var known = row("known", "12.5", "32");
        var missing = row("unknown", null, "33");
        var full = plan("fixture-plan", known);
        accepts(full, State.READY, Decision.READY_FOR_FIXTURE);
        accepts(plan("fixture-zero", row("zero", "0", "20")), State.READY, Decision.READY_FOR_FIXTURE);
        accepts(plan("fixture-partial", known, missing), State.UNKNOWN, Decision.REFUSE_MISSING);
        accepts(plan("fixture-unknown", missing), State.UNKNOWN, Decision.REFUSE_MISSING);
        refuses(pin(full), SNAP, plan("fixture-other", known));
        refuses(pin(full), snapshot(3), full);
        refuses(pin(full), SNAP, plan("fixture-plan", row("known", "12.5", "33")));
        var work = new Snapshot(Scope.WORK, SNAP.fixtureId(), SNAP.epoch(), SNAP.revision(),
                SNAP.settingsRevision(), SNAP.inputDigest(), CUT);
        refuses(new SyntheticMealInput.Pin(work, full, "meal", END), work, full);
        var alternate = SyntheticMealInput.prepare(new SyntheticMealInput.Pin(SNAP, full, "not-pinned-by-gate", END),
                new SyntheticMealInput.Offered(SNAP, full)).orElseThrow();
        if (gate(alternate) != Decision.REFUSE_EVIDENCE) throw new AssertionError("Gate must retain its own pin");
        checked++;
        System.out.println("PASS " + checked + " synthetic MEAL producer-to-gate cases (no model values)");
    }
}
