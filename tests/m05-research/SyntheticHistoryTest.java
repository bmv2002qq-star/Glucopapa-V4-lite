package org.glukopapa.v4.lite.research.iob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.*;

public final class SyntheticHistoryTest {
    private static Instant t(long seconds) { return Instant.EPOCH.plusSeconds(seconds); }
    private static Stamp stamp(Scope scope, String profile, long epoch, long rev, long settings, long start, long end) {
        return new Stamp(scope, profile, epoch, rev, settings, t(start), t(end));
    }
    private static final Stamp PIN = stamp(Scope.SYNTHETIC, "invented", 2, 10, 3, 100, 200);
    private static final Expectation EXPECT = new Expectation(PIN, "model-A");
    private static Head head(String id, long v, long rev, long occurred, long confirmed,
                             Kind kind, State state, String model, String unit, String amount) {
        return new Head(id, v, rev, t(occurred), t(confirmed), kind, state, model, unit,
                        amount == null ? null : new BigDecimal(amount));
    }
    private static void assertResult(Result r, Status expected, Head... expectedRows) {
        if (r.status() != expected || !r.eligible().equals(List.of(expectedRows)))
            throw new AssertionError(r);
    }
    private static Result run(Head... rows) { return select(EXPECT, new Batch(PIN, true, List.of(rows))); }
    public static void main(String[] args) {
        var old = head("a", 1, 1, 101, 102, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", "2");
        var current = head("a", 2, 4, 100, 190, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", "1.25");
        var another = head("b", 1, 2, 110, 111, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", "3");
        var basal = head("z", 1, 1, 150, 150, Kind.BASAL, State.CONFIRMED, null, null, null);
        var voided = head("v", 2, 4, 150, 200, Kind.RAPID, State.VOIDED, null, null, null);
        assertResult(run(another, basal, current, voided), Status.READY, current, another);
        assertResult(run(), Status.READY);
        assertResult(run(basal, voided), Status.READY);
        assertResult(run(old, current), Status.INVALID);
        assertResult(select(EXPECT, new Batch(PIN, false, List.of())), Status.UNKNOWN_HISTORY);
        assertResult(select(EXPECT, new Batch(PIN, false, List.of(current))), Status.UNKNOWN_HISTORY);
        assertResult(select(EXPECT, new Batch(stamp(Scope.WORK, "invented", 2, 10, 3, 100, 200),
                true, List.of())), Status.INVALID);

        var stale = List.of(stamp(Scope.SYNTHETIC, "other", 2, 10, 3, 100, 200),
                            stamp(Scope.SYNTHETIC, "invented", 1, 10, 3, 100, 200),
                            stamp(Scope.SYNTHETIC, "invented", 2, 9, 3, 100, 200),
                            stamp(Scope.SYNTHETIC, "invented", 2, 10, 2, 100, 200),
                            stamp(Scope.SYNTHETIC, "invented", 2, 10, 3, 101, 200),
                            stamp(Scope.SYNTHETIC, "invented", 2, 10, 3, 100, 201));
        for (var s : stale) assertResult(select(EXPECT, new Batch(s, true, List.of(current))), Status.STALE_SNAPSHOT);

        assertResult(run(current, head("x", 1, 1, 101, 102, Kind.RAPID, State.CONFIRMED, "other", "fixture-q", "3")),
                Status.UNKNOWN_INPUT);
        assertResult(run(current, head("x", 1, 1, 101, 102, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", null)),
                Status.UNKNOWN_INPUT);
        assertResult(run(head("x", 1, 1, 101, 102, Kind.RAPID, State.CONFIRMED, "model-A", "different", "3")),
                Status.INVALID);
        assertResult(run(head("x", 1, 1, 200, 200, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", "3")),
                Status.INVALID);
        assertResult(run(head("x", 1, 1, 120, 201, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", "3")),
                Status.INVALID);
        assertResult(run(head("x", 1, 11, 120, 121, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", "3")),
                Status.INVALID);
        assertResult(run(head("x", 1, 1, 120, 121, Kind.RAPID, State.CONFIRMED, "model-A", "fixture-q", "-1")),
                Status.INVALID);
        System.out.println("PASS 20/20 synthetic M05 admission assertions; no numerical IOB is produced");
    }
}
