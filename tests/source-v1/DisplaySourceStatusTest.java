import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.*;
import org.glukopapa.v4.lite.source.XdripDisplayContract.*;
import static org.glukopapa.v4.lite.source.DisplaySourceStatus.State.*;

public final class DisplaySourceStatusTest {
    static final Instant NOW = Instant.parse("2000-01-01T12:00:00Z");
    static final Duration AGE = Duration.ofMinutes(10);
    static final String SIGNER = "a".repeat(64);
    static final Pin PIN = new Pin(XdripDisplayContract.DEFAULT_PACKAGE, XdripDisplayContract.AUTHORITY, SIGNER, 1);
    static final Observed TRUSTED = new Observed(PIN.packageName(), PIN.authority(), SIGNER, 1, 10101, true, true, true);
    static final Observed WRONG_SIGNER = new Observed(PIN.packageName(), PIN.authority(), "b".repeat(64), 1, 10101, true, true, true);
    static final CgmIntake INTAKE = new CgmIntake(Duration.ofSeconds(30));
    static int count;

    static final class Port implements ProviderReadGate.Port {
        Observed before = TRUSTED, after = TRUSTED;
        DisplayRow row = row(0, false, false);
        RuntimeException failure;
        int observes, reads;
        public Observed observe() { return observes++ == 0 ? before : after; }
        public DisplayRow readDisplay() { reads++; if (failure != null) throw failure; return row; }
    }

    static DisplayRow row(long ageSeconds, Boolean stale, Boolean veryStale) {
        return new DisplayRow(NOW.minusSeconds(ageSeconds).toEpochMilli(), BigDecimal.valueOf(120), null, stale, veryStale);
    }
    static void check(Port p, Pin pin, Clock clock, DisplaySourceStatus.State expected, int reads, int observes, Instant time) {
        var r = DisplaySourceStatus.check("fixture", pin, p, clock, AGE, INTAKE);
        if (r.state() != expected || r.historyProven() || !java.util.Objects.equals(r.measuredAt(), time) ||
            p.reads != reads || p.observes != observes) throw new AssertionError(expected + " != " + r);
        count++;
    }
    static void check(Port p, DisplaySourceStatus.State expected, int reads, int observes, Instant time) {
        check(p, PIN, Clock.fixed(NOW, ZoneOffset.UTC), expected, reads, observes, time);
    }
    public static void main(String[] args) {
        check(new Port(), null, Clock.fixed(NOW, ZoneOffset.UTC), NOT_CONFIGURED, 0, 0, null);
        var p = new Port(); p.before = null; check(p, ABSENT, 0, 1, null);
        p = new Port(); p.before = WRONG_SIGNER; check(p, IDENTITY_REJECTED, 0, 1, null);
        p = new Port(); p.after = WRONG_SIGNER; check(p, IDENTITY_CHANGED, 1, 2, null);
        p = new Port(); p.after = null; p.row = null; check(p, IDENTITY_CHANGED, 1, 2, null);
        p = new Port(); p.failure = new SecurityException("controlled"); check(p, READ_DENIED, 1, 1, null);
        p = new Port(); p.failure = new IllegalStateException("controlled"); check(p, UNAVAILABLE, 1, 1, null);
        p = new Port(); p.failure = new IllegalArgumentException("controlled"); check(p, INVALID_SAMPLE, 1, 1, null);
        p = new Port(); p.row = null; check(p, NO_SAMPLE, 1, 2, null);
        p = new Port(); p.row = new DisplayRow(0, BigDecimal.ONE, null, false, false); check(p, INVALID_SAMPLE, 1, 2, null);
        p = new Port(); p.row = new DisplayRow(NOW.toEpochMilli(), null, null, false, false); check(p, NO_SAMPLE, 1, 2, null);
        p = new Port(); p.row = new DisplayRow(NOW.toEpochMilli(), BigDecimal.ZERO, null, false, false); check(p, INVALID_SAMPLE, 1, 2, null);
        p = new Port(); p.row = row(-31, false, false); check(p, INVALID_SAMPLE, 1, 2, null);
        p = new Port(); p.row = row(-1, false, false); check(p, FRESHNESS_UNKNOWN, 1, 2, null);
        p = new Port(); p.row = row(0, null, false); check(p, FRESHNESS_UNKNOWN, 1, 2, null);
        p = new Port(); p.row = row(0, false, null); check(p, FRESHNESS_UNKNOWN, 1, 2, null);
        p = new Port(); p.row = row(0, true, null); check(p, STALE_DISPLAY_ONLY, 1, 2, NOW);
        p = new Port(); p.row = row(0, false, true); check(p, STALE_DISPLAY_ONLY, 1, 2, NOW);
        p = new Port(); p.row = row(601, null, null); check(p, STALE_DISPLAY_ONLY, 1, 2, NOW.minusSeconds(601));
        p = new Port(); p.row = row(600, false, false); check(p, RECENT_DISPLAY_ONLY, 1, 2, NOW.minusSeconds(600));
        var elapsed = List.of(NOW, NOW.plusSeconds(1)).iterator();
        Clock forward = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { throw new UnsupportedOperationException(); }
            public Instant instant() { return elapsed.next(); }
        };
        p = new Port(); p.row = row(600, false, false);
        check(p, PIN, forward, STALE_DISPLAY_ONLY, 1, 2, NOW.minusSeconds(600));
        var reversed = List.of(NOW.plusSeconds(1), NOW).iterator();
        Clock backward = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { throw new UnsupportedOperationException(); }
            public Instant instant() { return reversed.next(); }
        };
        check(new Port(), PIN, backward, FRESHNESS_UNKNOWN, 1, 2, null);
        if (!INTAKE.snapshot("fixture").isEmpty()) throw new AssertionError("Unexpected storage write");
        System.out.println("Display source status PASS: " + count + " scenarios; no sample persisted");
    }
}
