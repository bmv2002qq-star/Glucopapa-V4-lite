package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;

/**
 * Host-only arithmetic step fixture. Samples are unitless synthetic activity fractions.
 * Not a physiological curve, approved COB algorithm, or part of any APK.
 */
public final class SyntheticResidual {
    private SyntheticResidual() {}
    public static final int ONE = 1_000_000;
    private static final int MAX_STEPS = 4096;
    private static final int MAX_ROWS = 500;
    public enum Shape { POINT, RANGE }
    public enum Status { POINT, RANGE, UNKNOWN_HISTORY, UNKNOWN_AMOUNT, INVALID }
    public record Band(int low, int high) {}
    public record Curve(String version, Shape shape, List<Band> bands) {
        public Curve {
            bands = List.copyOf(bands);
            if (!key(version) || shape == null || bands.isEmpty() || bands.size() > MAX_STEPS)
                throw new IllegalArgumentException("Invalid fixture curve");
            var previous = new Band(ONE, ONE);
            for (var b : bands) {
                if (b.low() < 0 || b.low() > b.high() ||
                        b.low() > previous.low() || b.high() > previous.high() ||
                        (shape == Shape.POINT && b.low() != b.high()))
                    throw new IllegalArgumentException("Invalid fixture band");
                previous = b;
            }
            if (previous.high() != 0) throw new IllegalArgumentException("Fixture must end at zero");
        }
    }
    public record Row(String id, long tick, BigDecimal amount) {}
    public record Batch(long from, long asOf, boolean completeFixture, List<Row> rows) {}
    public record Result(Status status, String curveVersion, BigDecimal low, BigDecimal high) {}

    private static boolean key(String s) {
        return s != null && s.matches("[A-Za-z0-9._-]{1,80}");
    }
    private static Result unknown(Curve c, Status status) {
        return new Result(status, c == null ? null : c.version(), null, null);
    }
    /** Coverage is [from, asOf); age zero is the current unclosed tick and is excluded. */
    public static Result evaluate(Curve c, Batch batch) {
        if (c == null || batch == null || batch.from() < 0 || batch.asOf() < batch.from() ||
                batch.rows() == null || batch.rows().size() > MAX_ROWS)
            return unknown(c, Status.INVALID);
        int horizon = c.bands().size();
        if (!batch.completeFixture() || batch.asOf() - batch.from() < horizon)
            return unknown(c, Status.UNKNOWN_HISTORY);
        var ids = new HashSet<String>();
        BigDecimal low = BigDecimal.ZERO, high = BigDecimal.ZERO;
        boolean missing = false;
        for (var row : batch.rows()) {
            if (row == null || !key(row.id()) || !ids.add(row.id()) ||
                    row.tick() < batch.from() || row.tick() >= batch.asOf())
                return unknown(c, Status.INVALID);
            var amount = row.amount();
            if (amount != null && (amount.signum() < 0 || amount.precision() > 18 ||
                    amount.scale() < 0 || amount.scale() > 9))
                return unknown(c, Status.INVALID);
            long age = batch.asOf() - row.tick();
            if (age > horizon) continue;
            var b = c.bands().get((int) age - 1);
            if (amount == null) { missing |= b.high() != 0; continue; }
            low = low.add(amount.multiply(BigDecimal.valueOf(b.low(), 6)));
            high = high.add(amount.multiply(BigDecimal.valueOf(b.high(), 6)));
        }
        if (missing) return unknown(c, Status.UNKNOWN_AMOUNT);
        return new Result(c.shape() == Shape.POINT ? Status.POINT : Status.RANGE, c.version(), low, high);
    }
}
