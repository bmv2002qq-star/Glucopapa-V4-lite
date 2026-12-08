package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import java.util.Optional;
import org.glukopapa.v4.lite.plate.PortionLedger;

/** Synthetic-only MEAL bridge; does not read or write records or produce a model result. */
public final class SyntheticMealInput {
    private SyntheticMealInput() {}

    /** Built independently by the fixture harness, never from the offered input. */
    public record Pin(SyntheticInputGate.Snapshot snapshot, PortionLedger.Plan plan, String evidence, Instant expires) {}
    public record Offered(SyntheticInputGate.Snapshot snapshot, PortionLedger.Plan plan) {}

    public static Optional<SyntheticInputGate.Input> prepare(Pin pin, Offered offered) {
        if (pin == null || offered == null || pin.plan() == null || pin.snapshot() == null
                || pin.snapshot().scope() != SyntheticInputGate.Scope.FIXTURE
                || pin.snapshot().captured() == null || pin.expires() == null
                || !pin.snapshot().captured().isBefore(pin.expires())
                || pin.evidence() == null || !pin.evidence().matches("[A-Za-z0-9._-]{1,80}")
                || !pin.snapshot().equals(offered.snapshot()) || !pin.plan().equals(offered.plan())) {
            return Optional.empty();
        }
        // Plan equality pins identity, amounts, units, versions and label bases; its rows are immutable.
        var description = SyntheticMealNutrition.describe(pin.plan());
        var state = description.unknownCarbRows() == 0 && description.completeCarbsG() != null
                ? SyntheticInputGate.State.READY : SyntheticInputGate.State.UNKNOWN;
        return Optional.of(new SyntheticInputGate.Input(SyntheticInputGate.Role.MEAL, pin.snapshot(),
                SyntheticInputGate.Shape.PREPARED, state, pin.evidence(), pin.expires(), null));
    }
}
