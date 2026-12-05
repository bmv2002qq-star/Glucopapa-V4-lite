package org.glukopapa.v4.lite.contract;

import java.util.Objects;
import java.time.Instant;

/** Pure state transition contract; not a durable store or permission to perform a physical action. */
public final class FactIntent {
    private FactIntent() {}
    private static final long MAX=9007199254740991L;
    public enum Kind { MEAL, INJECTION }
    public enum Phase { DRAFT, CONFIRMED, SUBMISSION_STARTED, UNKNOWN_OUTCOME, RECORDED, CANCELLED }
    public enum Outcome { COMMITTED, UNKNOWN_OUTCOME, DENIED, CONFLICT, NOT_AVAILABLE }
    public record Key(String profile,String owner,String requestId,long epoch) {
        public Key {
            requireId(profile); requireId(requestId);
            if(!("M02".equals(owner)||"M03".equals(owner)) || epoch<0 || epoch>MAX)
                throw new IllegalArgumentException("Invalid scope");
        }
    }
    public record Intent(Key key,Kind kind,String digest,Instant occurredAt,Instant confirmedAt,Phase phase,
                         String recordedFactId,Long recordVersion) {
        public Intent {
            Objects.requireNonNull(key); Objects.requireNonNull(kind); Objects.requireNonNull(occurredAt);
            Objects.requireNonNull(phase); requireDigest(digest);
            if((kind==Kind.MEAL)!=key.owner().equals("M02")) throw new IllegalArgumentException("Kind scope");
            boolean confirmed=phase!=Phase.DRAFT && phase!=Phase.CANCELLED;
            if(confirmed!=(confirmedAt!=null) || (confirmed && confirmedAt.isBefore(occurredAt)))
                throw new IllegalArgumentException("Confirmation mismatch");
            if(phase==Phase.RECORDED) {
                requireId(recordedFactId);
                if(recordVersion==null || recordVersion<1 || recordVersion>MAX) throw new IllegalArgumentException("Bad version");
            } else if(recordedFactId!=null || recordVersion!=null) throw new IllegalArgumentException("Unexpected fact");
        }
    }
    /** CORE must resolve a receipt from an authenticated operation and independently verified digest. */
    public record Receipt(Key key,String digest,Outcome outcome,String factId,Long version) {
        public Receipt {
            Objects.requireNonNull(key); requireDigest(digest); Objects.requireNonNull(outcome);
            if(outcome==Outcome.COMMITTED) {
                requireId(factId);
                if(version==null || version<1 || version>MAX) throw new IllegalArgumentException("Bad receipt");
            } else if(factId!=null || version!=null) throw new IllegalArgumentException("Unexpected fact");
        }
    }
    private static void requireId(String x) {
        if(x==null||x.isBlank()||x.length()>256) throw new IllegalArgumentException("Invalid ID");
    }
    private static void requireDigest(String x) {
        if(x==null || !x.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Bad digest");
    }
    private static void requirePhase(Intent i,Phase p) {
        if(i==null||i.phase()!=p) throw new IllegalStateException("Invalid transition");
    }
    public static Intent draft(Key key,Kind kind,String digest,Instant occurredAt) {
        return new Intent(key,kind,digest,occurredAt,null,Phase.DRAFT,null,null);
    }
    public static Intent confirmExistingFact(Intent i,Instant confirmedAt) {
        requirePhase(i,Phase.DRAFT);
        return new Intent(i.key(),i.kind(),FactCodec.confirmedDigest(i.key(),i.kind(),i.digest(),i.occurredAt(),confirmedAt),i.occurredAt(),confirmedAt,Phase.CONFIRMED,null,null);
    }
    public static Intent cancelDraft(Intent i) {
        requirePhase(i,Phase.DRAFT);
        return new Intent(i.key(),i.kind(),i.digest(),i.occurredAt(),null,Phase.CANCELLED,null,null);
    }
    /** Must be durably persisted before sending the record command. Never used to initiate treatment. */
    public static Intent beginSubmission(Intent i,long currentEpoch) {
        requirePhase(i,Phase.CONFIRMED);
        if(currentEpoch!=i.key().epoch()) return unknown(i);
        return new Intent(i.key(),i.kind(),i.digest(),i.occurredAt(),i.confirmedAt(),Phase.SUBMISSION_STARTED,null,null);
    }
    private static Intent unknown(Intent i) {
        return new Intent(i.key(),i.kind(),i.digest(),i.occurredAt(),i.confirmedAt(),Phase.UNKNOWN_OUTCOME,null,null);
    }
    /** Process recovery after confirmation is conservative: only receipt lookup / reconciliation. */
    public static Intent recover(Intent i) {
        Objects.requireNonNull(i);
        return i.phase()==Phase.CONFIRMED||i.phase()==Phase.SUBMISSION_STARTED?unknown(i):i;
    }
    public static Intent resolve(Intent i,Receipt receipt,long currentEpoch) {
        if(i==null || (i.phase()!=Phase.SUBMISSION_STARTED && i.phase()!=Phase.UNKNOWN_OUTCOME))
            throw new IllegalStateException("No unresolved submission");
        if(receipt==null || currentEpoch!=i.key().epoch() ||
           !i.key().equals(receipt.key()) || !i.digest().equals(receipt.digest()) ||
           receipt.outcome()!=Outcome.COMMITTED) return unknown(i);
        return new Intent(i.key(),i.kind(),i.digest(),i.occurredAt(),i.confirmedAt(),Phase.RECORDED,receipt.factId(),receipt.version());
    }
    public static boolean receiptLookupOnly(Intent i) {
        return i.phase()==Phase.UNKNOWN_OUTCOME || i.phase()==Phase.SUBMISSION_STARTED;
    }
}
