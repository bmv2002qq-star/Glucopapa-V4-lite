package org.glukopapa.v4.lite.attempt;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Exact GP4:DRAFT:2 framing of bytes validated by the caller; not an authority or a proof. */
public final class WorkAttemptDraftFraming {
    private WorkAttemptDraftFraming() {}

    public static String digest(String profile,String kind,String time,byte[] payload) throws IOException,GeneralSecurityException {
        var buffer=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(buffer)){
            out.writeUTF("GP4:DRAFT:2");out.writeUTF(profile);out.writeUTF(kind);out.writeUTF(time);
            out.writeInt(payload.length);out.write(payload);
        }
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(buffer.toByteArray()));
    }
}
