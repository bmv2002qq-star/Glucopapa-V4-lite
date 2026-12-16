package org.glukopapa.v4.lite.journal;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Historical recordkeeping only. No dosing, predictions, or normalization of raw CGM. */
public final class JournalReport {
    private JournalReport() {}
    public enum State { CONFIRMED, VOIDED }
    public enum Quality { VALID, UNVERIFIED_SOURCE, INVALID, UNKNOWN }
    public enum Freshness { FRESH, STALE, UNKNOWN }
    public enum History { PROVEN, NOT_PROVEN, UNKNOWN }
    public enum InsulinClass { RAPID,BASAL }
    public sealed interface Payload permits Cgm,Meal,Injection {}
    public record Cgm(BigDecimal normalizedMmolL,Quality quality,Freshness freshness) implements Payload {
        public Cgm {
            Objects.requireNonNull(quality); Objects.requireNonNull(freshness);
            if(normalizedMmolL!=null && normalizedMmolL.signum()<=0) throw new IllegalArgumentException("Invalid normalized CGM");
            if(quality==Quality.VALID && normalizedMmolL==null) throw new IllegalArgumentException("Missing valid CGM");
        }
        public BigDecimal displayValue() { return quality==Quality.VALID?normalizedMmolL:null; }
    }
    public record Meal(BigDecimal carbsG) implements Payload {
        public Meal { if(carbsG!=null && carbsG.signum()<0) throw new IllegalArgumentException("Negative recorded carbs"); }
    }
    public record Injection(InsulinClass insulinClass,BigDecimal recordedUnits) implements Payload {
        public Injection {
            Objects.requireNonNull(insulinClass); Objects.requireNonNull(recordedUnits);
            if(recordedUnits.signum()<=0) throw new IllegalArgumentException("Invalid recorded units");
        }
    }
    public record Fact(String id,String profile,long version,Instant occurred,State state,Payload payload) {
        public Fact {
            if(id==null || id.isBlank() || profile==null || profile.isBlank() || version<1)
                throw new IllegalArgumentException("Invalid identity");
            Objects.requireNonNull(occurred); Objects.requireNonNull(state); Objects.requireNonNull(payload);
        }
    }
    public record Period(Instant start,Instant end) {
        public Period {
            Objects.requireNonNull(start); Objects.requireNonNull(end);
            if(!start.isBefore(end)) throw new IllegalArgumentException("Empty period");
        }
        /** Fixed elapsed time, not a calendar day. The end is always exclusive. */
        public static Period last24Hours(Instant cutoff) {
            java.util.Objects.requireNonNull(cutoff);
            return new Period(cutoff.minus(java.time.Duration.ofHours(24)),cutoff);
        }
        public static Period days(LocalDate first,LocalDate endExclusive,ZoneId zone) {
            return new Period(first.atStartOfDay(zone).toInstant(),endExclusive.atStartOfDay(zone).toInstant());
        }
        boolean contains(Instant t) { return !t.isBefore(start) && t.isBefore(end); }
    }
    public record Coverage(boolean selectionComplete,boolean transferComplete,History history) {
        public Coverage { Objects.requireNonNull(history); }
    }
    public record RecordedTotal(BigDecimal knownSum,int knownCount,int unknownCount) {}
    public record Report(List<Fact> rows,Coverage coverage,RecordedTotal carbsG,RecordedTotal rapidUnits,
                         RecordedTotal basalUnits,int validCgmCount,int uncertainCgmCount) {}
    private static final class Total {
        BigDecimal sum; int known,unknown;
        void add(BigDecimal value) {
            if(value==null) { unknown++; return; }
            sum=sum==null?value:sum.add(value); known++;
        }
        RecordedTotal result() { return new RecordedTotal(sum,known,unknown); }
    }
    /** Input is the canonical latest revision of each fact, never a raw change log. */
    public static Report create(String profile,Period period,Coverage coverage,List<Fact> canonical) {
        if(profile==null || profile.isBlank()) throw new IllegalArgumentException("Missing profile");
        Objects.requireNonNull(period); Objects.requireNonNull(coverage);
        if(!coverage.transferComplete()) throw new IllegalStateException("Partial page chain");
        var seen=new HashSet<String>();
        var rows=new ArrayList<Fact>();
        Total carbs=new Total(),rapid=new Total(),basal=new Total();
        int valid=0,uncertain=0;
        for(Fact fact:List.copyOf(canonical)) {
            if(!profile.equals(fact.profile()) || !seen.add(fact.id())) throw new IllegalArgumentException("Duplicate or foreign fact");
            if(!period.contains(fact.occurred())) continue;
            rows.add(fact);
            if(fact.state()!=State.CONFIRMED) continue;
            if(fact.payload() instanceof Cgm c) {
                if(c.quality()==Quality.VALID) valid++; else uncertain++;
            } else if(fact.payload() instanceof Meal m) carbs.add(m.carbsG());
            else if(fact.payload() instanceof Injection i) {
                (i.insulinClass()==InsulinClass.RAPID?rapid:basal).add(i.recordedUnits());
            }
        }
        rows.sort(Comparator.comparing(Fact::occurred).thenComparing(Fact::id));
        return new Report(List.copyOf(rows),coverage,carbs.result(),rapid.result(),basal.result(),valid,uncertain);
    }
}
