package org.glukopapa.v4.lite.working;

import java.util.Objects;
import java.util.UUID;

/** Read-only attribution of a CORE fact receipt to a previously pinned session operation. */
final class SessionReceiptFence {
    enum Role { MEAL, INJECTION }

    record Operation(UUID sessionId, String profile, long epoch, Role role, UUID requestId) {
        Operation {
            Objects.requireNonNull(sessionId);
            Objects.requireNonNull(role);
            Objects.requireNonNull(requestId);
            if (profile == null || profile.isBlank() || epoch < 0)
                throw new IllegalArgumentException("Invalid session scope");
        }
    }

    record Receipt(UUID factId, long revision, String digest) {
        Receipt {
            Objects.requireNonNull(factId);
            if (revision < 1 || digest == null || !digest.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid receipt");
        }
    }

    interface CommittedReader {
        /** Canonical lookup of a COMMITTED receipt; absence/unknown returns null. No writes. */
        Receipt find(String profile, long epoch, Role role, UUID requestId);
    }

    private SessionReceiptFence() {}

    static Receipt attribute(Operation pinned, UUID activeSession, String activeProfile,
                             long activeEpoch, Receipt presented, CommittedReader reader) {
        Objects.requireNonNull(pinned);
        Objects.requireNonNull(reader);
        if (!pinned.sessionId().equals(activeSession) || !pinned.profile().equals(activeProfile)
            || pinned.epoch() != activeEpoch || presented == null) return null;
        Receipt canonical = reader.find(pinned.profile(), pinned.epoch(), pinned.role(), pinned.requestId());
        return canonical != null && presented.equals(canonical) ? canonical : null;
    }
}
