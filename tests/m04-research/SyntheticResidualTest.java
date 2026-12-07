package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.util.List;
import static org.glukopapa.v4.lite.research.cob.SyntheticResidual.*;

public final class SyntheticResidualTest {
    private static BigDecimal n(String s) { return new BigDecimal(s); }
    private static Row row(String id, long tick, String amount) {
        return new Row(id, tick, amount == null ? null : n(amount));
    }
    private static void estimate(Result r, Status status, String lo, String hi) {
        if (r.status() != status || r.low().compareTo(n(lo)) != 0 || r.high().compareTo(n(hi)) != 0)
            throw new AssertionError(r);
    }
    private static void unknown(Result r, Status status) {
        if (r.status() != status || r.low() != null || r.high() != null) throw new AssertionError(r);
    }
    public static void main(String[] args) {
        var point = new Curve("point-fixture", Shape.POINT, List.of(
                new Band(800_000, 800_000), new Band(300_000, 300_000), new Band(0, 0)));
        var range = new Curve("range-fixture", Shape.RANGE, List.of(
                new Band(250_000, 750_000), new Band(125_000, 500_000), new Band(0, 0)));
        var batch = new Batch(0, 10, true, List.of(row("a", 9, "1.25"), row("b", 8, "2")));
        estimate(evaluate(point, batch), Status.POINT, "1.6", "1.6");
        estimate(evaluate(range, batch), Status.RANGE, "0.5625", "1.9375");
        if (!evaluate(range, batch).curveVersion().equals("range-fixture")) throw new AssertionError();
        estimate(evaluate(range, new Batch(7, 10, true, List.of())), Status.RANGE, "0", "0");
        unknown(evaluate(range, new Batch(7, 10, false, List.of())), Status.UNKNOWN_HISTORY);
        unknown(evaluate(range, new Batch(8, 10, true, List.of())), Status.UNKNOWN_HISTORY);
        unknown(evaluate(range, new Batch(7, 10, true, List.of(row("missing", 9, null)))), Status.UNKNOWN_AMOUNT);
        estimate(evaluate(range, new Batch(6, 10, true, List.of(row("expired", 6, null),
                row("ending", 7, null)))), Status.RANGE, "0", "0");
        unknown(evaluate(point, new Batch(7, 10, true, List.of(row("edge", 10, "1")))), Status.INVALID);
        unknown(evaluate(point, new Batch(7, 10, true, List.of(row("dup", 9, "1"),
                row("dup", 8, "2")))), Status.INVALID);
        unknown(evaluate(point, new Batch(7, 10, true, List.of(row("negative", 9, "-1")))), Status.INVALID);
        try {
            new Curve("bad", Shape.RANGE, List.of(new Band(0, 2), new Band(1, 2), new Band(0, 0)));
            throw new AssertionError("Increasing lower bound allowed");
        } catch (IllegalArgumentException expected) {}
        try {
            new Curve("bad", Shape.POINT, List.of(new Band(0, 1), new Band(0, 0)));
            throw new AssertionError("Point silently became a range");
        } catch (IllegalArgumentException expected) {}
        try {
            new Curve("bad", Shape.RANGE, List.of(new Band(0, 1)));
            throw new AssertionError("Unclosed fixture horizon");
        } catch (IllegalArgumentException expected) {}
        System.out.println("PASS 14/14 synthetic residual assertions; an unavailable result never carries numeric bounds");
    }
}
