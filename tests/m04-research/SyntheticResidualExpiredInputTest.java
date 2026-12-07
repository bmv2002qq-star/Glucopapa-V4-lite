package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.util.List;
import static org.glukopapa.v4.lite.research.cob.SyntheticResidual.*;

/** An expired row cannot hide a structurally invalid synthetic amount. */
public final class SyntheticResidualExpiredInputTest {
    public static void main(String[] args) {
        var curve = new Curve("fixture", Shape.POINT, List.of(new Band(500_000, 500_000), new Band(0, 0)));
        var active = new Row("active", 9, new BigDecimal("2"));
        var invalid = evaluate(curve, new Batch(5, 10, true,
                List.of(active, new Row("expired", 6, new BigDecimal("-1")))));
        if (invalid.status() != Status.INVALID || invalid.low() != null || invalid.high() != null)
            throw new AssertionError("A malformed known expired amount leaked a numerical result: " + invalid);
        var unknown = evaluate(curve, new Batch(5, 10, true, List.of(active, new Row("expired", 6, null))));
        if (unknown.status() != Status.POINT || unknown.low().compareTo(BigDecimal.ONE) != 0 ||
                unknown.high().compareTo(BigDecimal.ONE) != 0)
            throw new AssertionError("An unknown expired amount must not change the active synthetic result: " + unknown);
        System.out.println("PASS malformed expired input fails closed; unknown expired input is ignored");
    }
}
