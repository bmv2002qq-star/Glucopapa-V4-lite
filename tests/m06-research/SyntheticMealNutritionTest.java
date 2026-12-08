package org.glukopapa.v4.lite.research.calc;

import java.math.BigDecimal;
import java.util.List;
import org.glukopapa.v4.lite.plate.PortionLedger;
import static org.glukopapa.v4.lite.plate.PortionLedger.Unit.*;

final class SyntheticMealNutritionTest {
    public static void main(String[] args) {
        var a = portion("g", G, "12.5", "32");
        var b = portion("ml", ML, "50", null);
        var incomplete = describe(a, b);
        if (incomplete.knownCarbSubtotalG().compareTo(new BigDecimal("4")) != 0
                || incomplete.completeCarbsG() != null || incomplete.unknownCarbRows() != 1
                || !incomplete.planId().equals("fixture")
                || incomplete.rows().get(1).unit() != ML
                || !incomplete.rows().get(1).productVersion().equals("fixture-v1")) {
            throw new AssertionError("Partial synthetic nutrition must not become a complete total");
        }
        var unknown = describe(b);
        if (unknown.knownCarbSubtotalG() != null || unknown.completeCarbsG() != null
                || unknown.unknownCarbRows() != 1) {
            throw new AssertionError("Missing synthetic nutrition must not become zero");
        }
        var zero = describe(portion("zero", ML, "50", "0"));
        if (zero.completeCarbsG().signum() != 0 || zero.unknownCarbRows() != 0) {
            throw new AssertionError("Known zero must remain known");
        }
        var full = describe(a, portion("second", ML, "50", "8"));
        if (full.completeCarbsG().compareTo(new BigDecimal("8")) != 0) {
            throw new AssertionError("Complete known quantities must combine exactly");
        }
        System.out.println("PASS: M06 descriptive meal input preserves provenance, partial, unknown and known zero");
    }

    private static SyntheticMealNutrition.Preview describe(PortionLedger.Portion... rows) {
        return SyntheticMealNutrition.describe(new PortionLedger.Plan("fixture", List.of(rows)));
    }

    private static PortionLedger.Portion portion(String id, PortionLedger.Unit unit, String qty, String carbs) {
        var product = new PortionLedger.Product(id, "fixture-v1", "synthetic", unit,
                new PortionLedger.Nutrients(carbs == null ? null : new BigDecimal(carbs), null, null, null));
        return new PortionLedger.Portion(id, product, unit, new BigDecimal(qty));
    }
}
