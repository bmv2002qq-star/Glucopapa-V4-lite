package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Dedicated authenticated container for catalog snapshots. It neither touches SQLite
 * nor authorizes restoring a file. Callers must still inspect schema/profile/epoch.
 */
final class CatalogBackupEnvelope {
    private static final int MAGIC=0x47504345, VERSION=1, PURPOSE_CATALOG=2;
    private static final int SALT=16, IV=12, TAG=16, HEADER=4+1+1+4+SALT+IV, ROUNDS=600_000;
    static final int MAX_PLAIN=2*1024*1024;
    static final int MAX_PACKED=HEADER+MAX_PLAIN+TAG;
    private static final SecureRandom RANDOM=new SecureRandom();
    private CatalogBackupEnvelope() {}

    static byte[] pack(byte[] snapshot,char[] passphrase) throws IOException {
        if(snapshot==null || snapshot.length<1 || snapshot.length>MAX_PLAIN) throw new IOException("Snapshot size");
        checkPass(passphrase);
        byte[] salt=new byte[SALT],iv=new byte[IV];
        RANDOM.nextBytes(salt);RANDOM.nextBytes(iv);
        byte[] header=ByteBuffer.allocate(HEADER).putInt(MAGIC).put((byte)VERSION).put((byte)PURPOSE_CATALOG)
            .putInt(snapshot.length).put(salt).put(iv).array();
        try {
            var cipher=cipher(Cipher.ENCRYPT_MODE,passphrase,salt,iv,header);
            var sealed=cipher.doFinal(snapshot);
            return ByteBuffer.allocate(HEADER+sealed.length).put(header).put(sealed).array();
        } catch(GeneralSecurityException e) { throw new IOException("Could not protect snapshot",e); }
    }

    /** Validate framing before reading a file body. This is not authentication. */
    static byte[] readPacked(InputStream stream) throws IOException {
        if(stream==null)throw invalid();
        byte[] header=stream.readNBytes(HEADER);
        int plaintext=declaredPlain(header);
        byte[] packed=Arrays.copyOf(header,HEADER+plaintext+TAG);
        boolean complete=false;
        try {
            int bodyBytes=plaintext+TAG;
            if(stream.readNBytes(packed,HEADER,bodyBytes)!=bodyBytes || stream.read()!=-1)throw invalid();
            complete=true;
            return packed;
        } finally { if(!complete)Arrays.fill(packed,(byte)0); }
    }

    private static int declaredPlain(byte[] bytes) throws IOException {
        if(bytes.length<HEADER)throw invalid();
        var in=ByteBuffer.wrap(bytes);
        if(in.getInt()!=MAGIC || in.get()!=VERSION || in.get()!=PURPOSE_CATALOG)throw invalid();
        int size=in.getInt();
        if(size<1 || size>MAX_PLAIN)throw invalid();
        return size;
    }

    static byte[] unpack(byte[] packed,char[] passphrase) throws IOException {
        if(packed==null || packed.length<HEADER+TAG+1 || packed.length>MAX_PACKED) throw invalid();
        checkPass(passphrase);
        byte[] copy=packed.clone();
        int plaintext=declaredPlain(copy);
        if(copy.length!=HEADER+plaintext+TAG)throw invalid();
        var in=ByteBuffer.wrap(copy);in.position(HEADER-SALT-IV);
        byte[] salt=new byte[SALT],iv=new byte[IV];
        in.get(salt).get(iv);
        byte[] header=Arrays.copyOf(copy,HEADER);
        try {
            var cipher=cipher(Cipher.DECRYPT_MODE,passphrase,salt,iv,header);
            return cipher.doFinal(copy,HEADER,plaintext+TAG);
        } catch(GeneralSecurityException e) { throw invalid(); }
    }

    private static Cipher cipher(int mode,char[] passphrase,byte[] salt,byte[] iv,byte[] header)
            throws GeneralSecurityException {
        var derivation=new PBEKeySpec(passphrase,salt,ROUNDS,256);
        byte[] key=null;
        try {
            key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(derivation).getEncoded();
            var engine=Cipher.getInstance("AES/GCM/NoPadding");
            engine.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(TAG*8,iv));
            engine.updateAAD(header);
            return engine;
        } finally {
            derivation.clearPassword();
            if(key!=null)Arrays.fill(key,(byte)0);
        }
    }
    private static void checkPass(char[] value) throws IOException {
        if(value==null || value.length<12 || value.length>256) throw new IOException("Backup passphrase length");
        boolean text=false;
        for(char x:value) { if(!Character.isWhitespace(x))text=true; }
        if(!text) throw new IOException("Backup passphrase required");
    }
    private static IOException invalid() { return new IOException("Backup not authenticated"); }
}
