package org.glukopapa.v4.lite.research.calc;

import java.math.BigDecimal;
import java.util.List;
import org.glukopapa.v4.lite.plate.PortionLedger;

/** Descriptive meal input for host-only synthetic research, not a calculation authorization. */
final class SyntheticMealNutrition {
    private SyntheticMealNutrition() {}

    record Preview(String planId, List<PortionLedger.Line> rows,
                   BigDecimal knownCarbSubtotalG, int unknownCarbRows, BigDecimal completeCarbsG) {}

    static Preview describe(PortionLedger.Plan syntheticPlan) {
        var nutrition = PortionLedger.nutrition(syntheticPlan.intended());
        var carbs = nutrition.carbsG();
        return new Preview(syntheticPlan.planId(), nutrition.lines(), carbs.knownSum(),
                carbs.unknownCount(), carbs.unknownCount() == 0 ? carbs.knownSum() : null);
    }
}
