package org.glukopapa.v4.lite.source;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.XdripDisplayContract.*;

/** CORE source-status port. No display value, storage, alerts, or treatment output. */
public final class DisplaySourceStatus {
    private DisplaySourceStatus() {}

    public enum State {
        NOT_CONFIGURED, ABSENT, IDENTITY_REJECTED, IDENTITY_CHANGED,
        READ_DENIED, UNAVAILABLE, NO_SAMPLE, INVALID_SAMPLE,
        FRESHNESS_UNKNOWN, STALE_DISPLAY_ONLY, RECENT_DISPLAY_ONLY
    }

    public record Status(State state, Instant measuredAt) {
        public boolean historyProven() { return false; }
    }

    /** An ephemeral copy of the original provider display value, never a historical sample. */
    public record Preview(Status status, BigDecimal displayMgDl) {
        public Preview {
            Objects.requireNonNull(status);
            if (displayMgDl != null && (status.state() != State.RECENT_DISPLAY_ONLY ||
                    status.measuredAt() == null || displayMgDl.signum() <= 0))
                throw new IllegalArgumentException("Invalid read-only preview");
        }
    }

    private static Preview status(State state) {
        return new Preview(new Status(state, null), null);
    }

    /**
     * Reads one provider display row in a blocking worker (never the Android UI thread).
     * maxAge is an engineering visibility bound, not a treatment or alert threshold.
     * The port must be the existing fixed, read-only Android binding or a test double.
     */
    public static Status check(String profile, Pin pin, ProviderReadGate.Port port,
                               Clock clock, Duration maxAge, CgmIntake intake) {
        return inspect(profile, pin, port, clock, maxAge, intake, false).status();
    }

    public static Preview preview(String profile, Pin pin, ProviderReadGate.Port port,
                                  Clock clock, Duration maxAge, CgmIntake intake) {
        return inspect(profile, pin, port, clock, maxAge, intake, true);
    }

    private static Preview inspect(String profile, Pin pin, ProviderReadGate.Port port,
                                   Clock clock, Duration maxAge, CgmIntake intake, boolean show) {
        Objects.requireNonNull(port);
        Objects.requireNonNull(clock);
        Objects.requireNonNull(intake);
        if (profile == null || profile.isBlank() || profile.length() > 256 ||
            maxAge == null || maxAge.isZero() || maxAge.isNegative()) {
            throw new IllegalArgumentException("Invalid source status configuration");
        }
        final ProviderReadGate.CheckedRow checked;
        final Instant start = clock.instant();
        try {
            checked = ProviderReadGate.readRow(pin, port);
        } catch (ProviderReadGate.Rejected e) {
            return status(switch (e.reason) {
                case NO_PIN -> State.NOT_CONFIGURED;
                case ABSENT -> State.ABSENT;
                case IDENTITY_REJECTED -> State.IDENTITY_REJECTED;
                case IDENTITY_CHANGED -> State.IDENTITY_CHANGED;
            });
        } catch (SecurityException e) {
            return status(State.READ_DENIED);
        } catch (IllegalArgumentException e) {
            return status(State.INVALID_SAMPLE);
        } catch (RuntimeException e) {
            // The caller receives neither exception text nor possibly sensitive provider data.
            return status(State.UNAVAILABLE);
        }

        if (checked.row() == null) return status(State.NO_SAMPLE);

        final Instant received = clock.instant();
        final Observation observed;
        try {
            observed = XdripDisplayContract.decode(profile, pin, checked.identity(), checked.row(), received, intake);
        } catch (IllegalArgumentException | ArithmeticException e) {
            return status(State.INVALID_SAMPLE);
        }
        var reading = observed.reading();
        if (reading.quality() == CgmIntake.Quality.INVALID) return status(State.INVALID_SAMPLE);
        if (reading.quality() == CgmIntake.Quality.UNKNOWN) return status(State.NO_SAMPLE);
        // The upstream row is explicitly NOT a verified CGM feed. No promotion is allowed.
        if (reading.quality() != CgmIntake.Quality.UNVERIFIED_SOURCE ||
            reading.normalizedMmolL() != null || observed.historyProven()) return status(State.INVALID_SAMPLE);
        var measured = reading.raw().measured();
        if (received.isBefore(start) || measured.isAfter(received)) return status(State.FRESHNESS_UNKNOWN);
        if (Boolean.TRUE.equals(observed.upstreamStale()) ||
            Boolean.TRUE.equals(observed.upstreamReallyStale()) ||
            Duration.between(measured, received).compareTo(maxAge) > 0)
            return new Preview(new Status(State.STALE_DISPLAY_ONLY, measured), null);
        if (!Boolean.FALSE.equals(observed.upstreamStale()) ||
            !Boolean.FALSE.equals(observed.upstreamReallyStale()))
            return status(State.FRESHNESS_UNKNOWN);
        return new Preview(new Status(State.RECENT_DISPLAY_ONLY, measured), show ? reading.raw().value() : null);
    }
}
