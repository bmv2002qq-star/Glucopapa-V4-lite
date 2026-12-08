package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import javax.crypto.SecretKey;
import org.glukopapa.v4.lite.attempt.WorkAttemptBinding;
import org.glukopapa.v4.lite.attempt.WorkAttemptDraftFraming;

import static org.glukopapa.v4.lite.attempt.WorkAttemptBinding.*;

/** CORE-side attempt orchestration only: no transport, record staging or ledger authorization. */
final class WorkingProtectedAttempts {
    private static final int MAX_CANONICAL_BYTES=131_072;
    enum Code { ACCEPTED, NOT_CURRENT, MISSING_KEY, INVALID_PROOF, UNAVAILABLE }
    record Decision(Code code,Optional<Proof> proof) {
        Decision {
            if(code==null || proof==null || (code==Code.ACCEPTED)!=proof.isPresent())
                throw new IllegalArgumentException("Invalid attempt decision");
        }
    }
    private static Decision accepted(Proof proof){return new Decision(Code.ACCEPTED,Optional.of(proof));}
    private static Decision denied(Code code){return new Decision(code,Optional.empty());}


    /** Use only the existing trusted signing-key identity. Never substitute a key at verification. */
    interface Keys {
        /** May create the authorized key only if absent; must not replace an existing key. */
        SecretKey forFresh() throws IOException,GeneralSecurityException;
        /** Read only. Null means unavailable; must not issue, generate or renew anything. */
        SecretKey existing() throws IOException,GeneralSecurityException;
    }

    /** Produced by the server from its already validated canonical input, never a client digest. */
    record CanonicalDraft(String profile,Role role,Instant occurred,byte[] canonical) {
        CanonicalDraft {
            if(profile==null || profile.length()>128 || role==null || occurred==null || occurred.toString().length()>30
                || canonical==null || canonical.length==0 || canonical.length>MAX_CANONICAL_BYTES)
                throw new IllegalArgumentException("Invalid bounded canonical draft");
            canonical=canonical.clone();
        }
        @Override public byte[] canonical(){return canonical.clone();}
    }

    private final Supplier<Authority> resolve;
    private final Keys keys;

    /**
     * The resolver must recheck the true caller, owner, grant and ledger epoch, or return null.
     * A server adapter must use the same authority fence as grant/epoch changes during use, and
     * verify again before staging/commit. This class cannot establish a Binder or database lease.
     */
    WorkingProtectedAttempts(Supplier<Authority> resolve,Keys keys){
        this.resolve=Objects.requireNonNull(resolve);
        this.keys=Objects.requireNonNull(keys);
    }

    /** No caller-supplied ID or proof is accepted on this separate operation. */
    Decision issueFresh(Authority captured,CanonicalDraft draft){
        try {
            if(!matches(captured,draft))return denied(Code.NOT_CURRENT);
            String digest=digest(draft);
            if(!matches(captured,draft))return denied(Code.NOT_CURRENT);
            var key=keys.forFresh();
            if(!matches(captured,draft))return denied(Code.NOT_CURRENT);
            if(key==null)return denied(Code.MISSING_KEY);
            if(!usable(key))return denied(Code.UNAVAILABLE);
            var proof=new WorkAttemptBinding(key).issue(captured,digest);
            return matches(captured,draft)?accepted(proof):denied(Code.NOT_CURRENT);
        }catch(IOException|GeneralSecurityException|RuntimeException denied){return denied(Code.UNAVAILABLE);}
    }

    /** Verify and return the exact same proof, with no fallback to fresh issue or key creation. */
    Decision reuse(Authority captured,CanonicalDraft draft,Proof existing){
        try {
            if(existing==null)return denied(Code.INVALID_PROOF);
            if(!matches(captured,draft))return denied(Code.NOT_CURRENT);
            String digest=digest(draft);
            if(!matches(captured,draft))return denied(Code.NOT_CURRENT);
            var key=keys.existing();
            if(!matches(captured,draft))return denied(Code.NOT_CURRENT);
            if(key==null)return denied(Code.MISSING_KEY);
            if(!usable(key))return denied(Code.UNAVAILABLE);
            if(!new WorkAttemptBinding(key).accepts(captured,existing,digest))return denied(Code.INVALID_PROOF);
            return matches(captured,draft)?accepted(existing):denied(Code.NOT_CURRENT);
        }catch(IOException|GeneralSecurityException|RuntimeException denied){return denied(Code.UNAVAILABLE);}
    }

    /** Receipt lookup authenticates the digest carried by the existing proof, without draft bytes. */
    Decision lookup(Authority captured,Proof existing){
        try {
            if(existing==null)return denied(Code.INVALID_PROOF);
            if(captured==null || !captured.equals(resolve.get()))return denied(Code.NOT_CURRENT);
            var key=keys.existing();
            if(!captured.equals(resolve.get()))return denied(Code.NOT_CURRENT);
            if(key==null)return denied(Code.MISSING_KEY);
            if(!usable(key))return denied(Code.UNAVAILABLE);
            if(!new WorkAttemptBinding(key).accepts(captured,existing,existing.draftDigest()))
                return denied(Code.INVALID_PROOF);
            return captured.equals(resolve.get())?accepted(existing):denied(Code.NOT_CURRENT);
        }catch(IOException|GeneralSecurityException|RuntimeException denied){return denied(Code.UNAVAILABLE);}
    }

    private boolean matches(Authority captured,CanonicalDraft draft){
        return captured!=null && draft!=null && captured.profile().equals(draft.profile())
            && captured.role()==draft.role() && captured.equals(resolve.get());
    }

    private static boolean usable(SecretKey key){return key!=null && "HmacSHA256".equalsIgnoreCase(key.getAlgorithm());}
    private static String digest(CanonicalDraft draft)throws IOException,GeneralSecurityException {
        return WorkAttemptDraftFraming.digest(draft.profile(),draft.role().name(),draft.occurred().toString(),draft.canonical);
    }
}
