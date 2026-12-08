package org.glukopapa.v4.lite.research.iob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Host-only input proof using invented records; not a model, trusted transport, or APK class. */
public final class SyntheticHistory {
    private SyntheticHistory() {}
    public enum Status { READY, UNKNOWN_HISTORY, UNKNOWN_INPUT, STALE_SNAPSHOT, INVALID }
    public enum Kind { RAPID, BASAL }
    public enum State { CONFIRMED, VOIDED }
    public enum Scope { SYNTHETIC, WORK }
    public record Stamp(Scope scope, String profile, long epoch, long revision, long settingsRevision,
                        Instant from, Instant asOf) {}
    public record Head(String id, long version, long recordedRevision, Instant occurred, Instant confirmed,
                       Kind kind, State state, String model, String unit, BigDecimal amount) {}
    public record Batch(Stamp stamp, boolean complete, List<Head> heads) {
        public Batch { if (heads != null) heads = List.copyOf(heads); }
    }
    public record Expectation(Stamp stamp, String model) {}
    /** Classification metadata only; no basal amounts or model input are exposed. */
    public enum BasalDisposition { NOT_EVALUATED, NO_CONFIRMED_BASAL, EXCLUDED_FROM_RAPID }
    public record Result(Status status,List<Head> eligible,BasalDisposition basal) {
        public Result { eligible = List.copyOf(eligible); }
    }
    private static Result refused(Status status) {
        return new Result(status,List.of(),BasalDisposition.NOT_EVALUATED);
    }
    private static boolean token(String value) {
        return value != null && value.matches("[A-Za-z0-9._-]{1,80}");
    }
    private static boolean valid(Stamp s) {
        return s != null && s.scope() == Scope.SYNTHETIC && token(s.profile()) && s.epoch() >= 0
                && s.revision() >= 0 && s.settingsRevision() >= 0
                && s.from() != null && s.asOf() != null && s.from().isBefore(s.asOf());
    }
    /** A batch describes current heads in [from, asOf), with confirmation no later than the cut. */
    public static Result select(Expectation expected, Batch batch) {
        if (expected == null || !valid(expected.stamp()) || !token(expected.model()) || batch == null
                || !valid(batch.stamp()) || batch.heads() == null || batch.heads().size() > 500)
            return refused(Status.INVALID);
        var stamp = expected.stamp();
        if (!stamp.equals(batch.stamp())) return refused(Status.STALE_SNAPSHOT);
        if (!batch.complete()) return refused(Status.UNKNOWN_HISTORY);

        var eligible = new ArrayList<Head>();
        var ids = new HashSet<String>();
        boolean unknown = false, basal = false;
        for (var h : batch.heads()) {
            if (!token(h.id()) || !ids.add(h.id()) || h.version() < 1 || h.recordedRevision() < 1
                    || h.recordedRevision() > stamp.revision() || h.occurred() == null || h.confirmed() == null
                    || h.occurred().isBefore(stamp.from()) || !h.occurred().isBefore(stamp.asOf())
                    || h.confirmed().isBefore(h.occurred()) || h.confirmed().isAfter(stamp.asOf())
                    || h.kind() == null || h.state() == null)
                return refused(Status.INVALID);
            if (h.state()==State.VOIDED) continue;
            if (h.kind()==Kind.BASAL) { basal=true; continue; }
            // A declared foreign unit is an incompatibility even if its amount is missing.
            if(h.unit()!=null && !"fixture-q".equals(h.unit()))return refused(Status.INVALID);
            if (h.model() == null || !expected.model().equals(h.model()) || h.unit() == null || h.amount() == null) {
                unknown = true;
                continue;
            }
            // Unitless fixture quanta, not a conversion to or from any therapeutic unit.
            if (h.amount().signum() <= 0 || h.amount().precision() > 18
                    || h.amount().scale() < 0 || h.amount().scale() > 9)
                return refused(Status.INVALID);
            eligible.add(h);
        }
        if (unknown) return refused(Status.UNKNOWN_INPUT);
        eligible.sort(Comparator.comparing(Head::occurred).thenComparing(Head::id));
        return new Result(Status.READY,eligible,
            basal?BasalDisposition.EXCLUDED_FROM_RAPID:BasalDisposition.NO_CONFIRMED_BASAL);
    }
}
