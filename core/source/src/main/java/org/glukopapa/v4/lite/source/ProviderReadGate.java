package org.glukopapa.v4.lite.source;
import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.XdripDisplayContract.*;

/** Fixed, read-only source observation. No source approval or medical validation. */
public final class ProviderReadGate {
    private ProviderReadGate(){}
    public interface Port {
        Observed observe();
        DisplayRow readDisplay();
    }
    enum Rejection { NO_PIN, ABSENT, IDENTITY_REJECTED, IDENTITY_CHANGED }
    static final class Rejected extends SecurityException {
        final Rejection reason;
        Rejected(Rejection reason) { super(reason.name()); this.reason = reason; }
    }
    record CheckedRow(Observed identity, DisplayRow row) {}
    static CheckedRow readRow(Pin pin, Port port) {
        Objects.requireNonNull(port);
        if (pin == null) throw new Rejected(Rejection.NO_PIN);
        var before = port.observe();
        if (before == null) throw new Rejected(Rejection.ABSENT);
        if (!XdripDisplayContract.match(pin, before).matched())
            throw new Rejected(Rejection.IDENTITY_REJECTED);
        var row = port.readDisplay();
        var after = port.observe();
        if (!Objects.equals(before, after) || !XdripDisplayContract.match(pin, after).matched())
            throw new Rejected(Rejection.IDENTITY_CHANGED);
        return new CheckedRow(after, row);
    }
    public static Observation read(String profile, Pin pin, Port port, Instant received, CgmIntake intake) {
        Objects.requireNonNull(received);
        Objects.requireNonNull(intake);
        var checked = readRow(pin, port);
        if (checked.row() == null) throw new IllegalStateException("Provider returned no display row");
        return XdripDisplayContract.decode(profile, pin, checked.identity(), checked.row(), received, intake);
    }
}
