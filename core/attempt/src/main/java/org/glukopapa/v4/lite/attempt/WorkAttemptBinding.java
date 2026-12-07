package org.glukopapa.v4.lite.attempt;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

/** CORE-only attempt binding, independent of transport. No storage or IPC entry point. */
public final class WorkAttemptBinding {
    public enum Role { MEAL, INJECTION }
    /** Construct only from the current authenticated CORE lease, never from IPC fields. */
    public record Authority(String profile,Role role,int uid,String signer,long grant,long epoch) {
        public Authority {
            if(profile==null || !profile.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}") ||
                role==null || uid<=0 || !hex(signer) || grant<=0 || epoch<0)
                throw new IllegalArgumentException("Incomplete current authority");
        }
    }
    /** Client persists this exact envelope before first sending / may not renew it on retry. */
    public record Proof(UUID requestId,String draftDigest,String tag) {
        public Proof {
            if(requestId==null || requestId.version()!=4 || requestId.variant()!=2 || !hex(draftDigest) || !hex(tag))
                throw new IllegalArgumentException("Malformed attempt proof");
        }
    }
    private final SecretKey key;
    public WorkAttemptBinding(SecretKey key) { this.key=Objects.requireNonNull(key); }
    /** Caller already authorized this fresh attempt. Request IDs are minted here, never supplied by the client. */
    public Proof issue(Authority current,String draftDigest) throws GeneralSecurityException {
        if(!hex(draftDigest))throw new IllegalArgumentException("Expected exact draft digest");
        UUID id=UUID.randomUUID();
        return new Proof(id,draftDigest,HexFormat.of().formatHex(tag(current,id,draftDigest)));
    }
    /** Evaluate against current authority and independently recomputed exact draft digest. */
    public boolean accepts(Authority current,Proof attempt,String exactDraftDigest) throws GeneralSecurityException {
        if(current==null || attempt==null || !hex(exactDraftDigest))return false;
        byte[] declared=HexFormat.of().parseHex(attempt.draftDigest());
        if(!MessageDigest.isEqual(declared,HexFormat.of().parseHex(exactDraftDigest)))return false;
        return MessageDigest.isEqual(tag(current,attempt.requestId(),exactDraftDigest),HexFormat.of().parseHex(attempt.tag()));
    }
    private byte[] tag(Authority scope,UUID id,String digest) throws GeneralSecurityException {
        byte[] envelope;
        try {
            var buffer=new ByteArrayOutputStream();
            try(var data=new DataOutputStream(buffer)){
                data.writeUTF("GP4:CORE_ATTEMPT:1");
                data.writeUTF(scope.profile());
                data.writeUTF(scope.role().name());
                data.writeInt(scope.uid());
                data.write(HexFormat.of().parseHex(scope.signer()));
                data.writeLong(scope.grant());
                data.writeLong(scope.epoch());
                data.writeLong(id.getMostSignificantBits());
                data.writeLong(id.getLeastSignificantBits());
                data.write(HexFormat.of().parseHex(digest));
            }
            envelope=buffer.toByteArray();
        }catch(IOException e){throw new IllegalStateException("Attempt encoding failed",e);}
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(key);
        return mac.doFinal(envelope);
    }
    private static boolean hex(String text){return text!=null && text.matches("[0-9a-f]{64}");}
}
