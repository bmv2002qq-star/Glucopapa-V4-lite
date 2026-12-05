package org.glukopapa.v4.lite.contract;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/** Metadata-only draft gate. Does not authorize access, attest evidence, or release a clinical result. */
public final class ResultStamp {
    private ResultStamp() {}
    public enum Model { COB, IOB, CALC }
    public enum Scope { TEST, RESEARCH }
    public enum Status { MODEL_ESTIMATE, UNKNOWN, INVALID, STALE }
    public enum Decision { METADATA_MATCH, INVALID, NOT_AVAILABLE, NOT_PROVEN, STALE, SCOPE_MISMATCH }
    private static final long MAX_REV = 9007199254740991L;
    private static final Pattern UTC = Pattern.compile(
        "[0-9]{4}-[0-9]{2}-[0-9]{2}T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](?:\\.[0-9]{1,9})?Z");
    private static final Pattern DIGEST = Pattern.compile("[a-f0-9]{64}");

    public record Metadata(Model model, Scope scope, Status status, String profileId,
        String version, String digest, long inputRevision, long restoreEpoch, long settingsRevision,
        String asOfUtc, String validUntilUtc, String evidenceRef) {}
    /** Expected fields MUST be produced by CORE from independently trusted state, not copied from the result. */
    public record Expected(Model model, Scope scope, String profileId, String version, String digest,
        long inputRevision, long restoreEpoch, long settingsRevision, String snapshotUtc,
        String nowUtc, String verifiedEvidenceRef) {}

    private static boolean id(String s) {
        return s != null && s.length() <= 256 && !s.isBlank();
    }
    private static boolean digest(String s) { return s != null && DIGEST.matcher(s).matches(); }
    private static boolean rev(long n) { return n >= 0 && n <= MAX_REV; }
    private static Instant utc(String s) {
        if (s == null || !UTC.matcher(s).matches() || s.startsWith("0000")) return null;
        try { return Instant.parse(s); } catch (DateTimeParseException e) { return null; }
    }
    public static Decision check(Metadata m, Expected e) {
        if (m == null || e == null || m.model() == null || e.model() == null ||
            m.scope() == null || e.scope() == null || m.status() == null ||
            !id(m.profileId()) || !id(e.profileId()) || !id(m.version()) || !id(e.version()) ||
            !digest(m.digest()) || !digest(e.digest()) ||
            !rev(m.inputRevision()) || !rev(e.inputRevision()) ||
            !rev(m.restoreEpoch()) || !rev(e.restoreEpoch()) ||
            !rev(m.settingsRevision()) || !rev(e.settingsRevision())) return Decision.INVALID;
        Instant start = utc(m.asOfUtc()), end = utc(m.validUntilUtc()),
            snapshot = utc(e.snapshotUtc()), now = utc(e.nowUtc());
        if (start == null || end == null || snapshot == null || now == null ||
            !start.isBefore(end) || snapshot.isAfter(now)) return Decision.INVALID;
        if (m.scope() != e.scope() || m.model() != e.model() ||
            (m.model() == Model.CALC && m.scope() != Scope.TEST)) return Decision.SCOPE_MISMATCH;
        if (m.status() != Status.MODEL_ESTIMATE) return Decision.NOT_AVAILABLE;
        if (!m.profileId().equals(e.profileId()) || !m.version().equals(e.version()) ||
            !m.digest().equals(e.digest()) || m.inputRevision() != e.inputRevision() ||
            m.restoreEpoch() != e.restoreEpoch() || m.settingsRevision() != e.settingsRevision() ||
            start.isAfter(snapshot) || !now.isBefore(end)) return Decision.STALE;
        if (!id(e.verifiedEvidenceRef()) || !id(m.evidenceRef()) ||
            !e.verifiedEvidenceRef().equals(m.evidenceRef())) return Decision.NOT_PROVEN;
        return Decision.METADATA_MATCH;
    }
}
