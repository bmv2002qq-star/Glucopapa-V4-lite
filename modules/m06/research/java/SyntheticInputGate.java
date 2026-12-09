package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;

/** Metadata-only host proof. No data reading, recommendation, numeric output, or Android dependency. */
public final class SyntheticInputGate {
    private SyntheticInputGate() {}
    public enum Role { MEAL, CGM, SETTINGS, COB, IOB }
    public enum Shape { PREPARED, POINT, RANGE }
    public enum State { READY, UNKNOWN }
    public enum Scope { FIXTURE, WORK }
    public enum Decision { READY_FOR_FIXTURE, REFUSE_SCOPE, REFUSE_SNAPSHOT, REFUSE_MISSING,
        REFUSE_DUPLICATE, REFUSE_EVIDENCE, REFUSE_STALE, REFUSE_SHAPE }
    public record Snapshot(Scope scope, String fixtureId, long epoch, long revision, long settingsRevision,
                           String inputDigest, Instant captured) {}
    public record Input(Role role, Snapshot snapshot, Shape shape, State state, String evidence,
                        Instant expires, ResultStamp.Metadata model) {}
    public record Expected(Snapshot snapshot, Instant now, Instant fixtureDeadline, List<Pin> pins) {
        public Expected {
            // Keep the independently provisioned reference stable through input preparation.
            // Preserve null entries so the gate can report an evidence failure, rather than throw.
            pins = pins == null || pins.size() != Role.values().length ? null
                : Collections.unmodifiableList(new ArrayList<>(pins));
        }
    }
    public record Pin(Role role, String evidence, String modelVersion, Shape shape) {}

    private static boolean token(String s) { return s != null && s.matches("[A-Za-z0-9._-]{1,80}"); }
    private static boolean validSnap(Snapshot s) {
        return s != null && token(s.fixtureId()) && s.epoch() >= 0 && s.revision() >= 0
                && s.settingsRevision() >= 0 && s.inputDigest() != null && s.inputDigest().matches("[a-f0-9]{64}")
                && s.captured() != null;
    }
    private static ResultStamp.Model model(Role role) {
        return switch (role) {
            case COB -> ResultStamp.Model.COB;
            case IOB -> ResultStamp.Model.IOB;
            default -> null;
        };
    }
    private static boolean correctShape(Role role, Shape shape) {
        return switch (role) {
            case COB -> shape == Shape.POINT || shape == Shape.RANGE;
            case IOB -> shape == Shape.POINT;
            default -> shape == Shape.PREPARED;
        };
    }

    /** Expectations must originate independently of the supplied records; this code is not an authenticator. */
    public static Decision check(Expected expected, List<Input> input) {
        if (expected == null || !validSnap(expected.snapshot()) || expected.now() == null
                || expected.now().isBefore(expected.snapshot().captured())) return Decision.REFUSE_SNAPSHOT;
        Snapshot s = expected.snapshot();
        if (s.scope() != Scope.FIXTURE) return Decision.REFUSE_SCOPE;
        // The fixture authority, not a supplied input or model, defines the outer deadline.
        if (expected.fixtureDeadline() == null || !s.captured().isBefore(expected.fixtureDeadline())
                || !expected.now().isBefore(expected.fixtureDeadline())) return Decision.REFUSE_STALE;
        if (expected.pins() == null || expected.pins().size() != Role.values().length)
            return Decision.REFUSE_EVIDENCE;

        var pins = new EnumMap<Role, Pin>(Role.class);
        var evidenceByRole = new HashSet<String>();
        for (Pin p : expected.pins()) {
            if (p == null || p.role() == null || !token(p.evidence())
                    || !evidenceByRole.add(p.evidence()) || !correctShape(p.role(), p.shape())
                    || (model(p.role()) == null ? p.modelVersion() != null : !token(p.modelVersion()))
                    || pins.putIfAbsent(p.role(), p) != null) return Decision.REFUSE_EVIDENCE;
        }
        if (input == null) return Decision.REFUSE_MISSING;
        var found = new EnumMap<Role, Input>(Role.class);
        for (Input i : input) {
            if (i == null || i.role() == null) return Decision.REFUSE_MISSING;
            if (found.putIfAbsent(i.role(), i) != null) return Decision.REFUSE_DUPLICATE;
        }
        if (found.size() != Role.values().length) return Decision.REFUSE_MISSING;
        for (Role role : Role.values()) {
            Input i = found.get(role);
            Pin p = pins.get(role);
            if (!validSnap(i.snapshot())) return Decision.REFUSE_SNAPSHOT;
            if (i.snapshot().scope() != Scope.FIXTURE) return Decision.REFUSE_SCOPE;
            if (!s.equals(i.snapshot())) return Decision.REFUSE_SNAPSHOT;
            if (i.state() != State.READY) return Decision.REFUSE_MISSING;
            if (i.shape() != p.shape()) return Decision.REFUSE_SHAPE;
            if (!p.evidence().equals(i.evidence())) return Decision.REFUSE_EVIDENCE;
            if (i.expires() == null || !expected.now().isBefore(i.expires())
                    || i.expires().isAfter(expected.fixtureDeadline())) return Decision.REFUSE_STALE;

            ResultStamp.Model m = model(role);
            if (m == null) {
                if (i.model() != null) return Decision.REFUSE_EVIDENCE;
                continue;
            }
            var metadata = i.model();
            if (metadata == null) return Decision.REFUSE_MISSING;
            if (!s.captured().toString().equals(metadata.asOfUtc())
                    || !i.expires().toString().equals(metadata.validUntilUtc())) return Decision.REFUSE_STALE;
            var pin = new ResultStamp.Expected(m, ResultStamp.Scope.TEST, s.fixtureId(), p.modelVersion(),
                    s.inputDigest(), s.revision(), s.epoch(), s.settingsRevision(), s.captured().toString(),
                    expected.now().toString(), p.evidence());
            var result = ResultStamp.check(metadata, pin);
            if (result != ResultStamp.Decision.METADATA_MATCH) return switch(result) {
                case STALE -> Decision.REFUSE_STALE;
                case SCOPE_MISMATCH -> Decision.REFUSE_SCOPE;
                case NOT_AVAILABLE -> Decision.REFUSE_MISSING;
                default -> Decision.REFUSE_EVIDENCE;
            };
        }
        return Decision.READY_FOR_FIXTURE;
    }
}
