package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class WorkingBackupEnvelopeTest {
    interface Cmd { void run() throws Exception; }
    private static void check(boolean yes) { if(!yes)throw new AssertionError("Backup control failed"); }
    private static void reject(Cmd work) throws Exception {
        try { work.run(); } catch(IOException expected) { return; }
        throw new AssertionError("Malformed backup accepted");
    }
    public static void main(String[] args) throws Exception {
        var lock="synthetic-test-passphrase".toCharArray();
        var src="fixture only: not a database or a real record".getBytes(StandardCharsets.UTF_8);
        var a=WorkingBackupEnvelope.pack(src,lock);
        check(Arrays.equals(src,WorkingBackupEnvelope.unpack(a,lock)));
        check(!Arrays.equals(a,WorkingBackupEnvelope.pack(src,lock)));
        check(!new String(a,StandardCharsets.ISO_8859_1).contains("fixture only"));
        reject(()->WorkingBackupEnvelope.unpack(a,"wrong test passphrase".toCharArray()));
        var damaged=a.clone();damaged[damaged.length-1]^=1;
        reject(()->WorkingBackupEnvelope.unpack(damaged,lock));
        var header=a.clone();header[10]^=1;
        reject(()->WorkingBackupEnvelope.unpack(header,lock));
        var version=a.clone();version[4]=8;
        reject(()->WorkingBackupEnvelope.unpack(version,lock));
        reject(()->WorkingBackupEnvelope.unpack(Arrays.copyOf(a,a.length-1),lock));
        reject(()->WorkingBackupEnvelope.unpack(Arrays.copyOf(a,a.length+1),lock));
        reject(()->WorkingBackupEnvelope.unpack(new byte[WorkingBackupEnvelope.MAX_PACKED+1],lock));
        reject(()->WorkingBackupEnvelope.pack(src,"short".toCharArray()));
        check(Arrays.equals(a,WorkingBackupEnvelope.readPacked(new ByteArrayInputStream(a))));
        reject(()->WorkingBackupEnvelope.readPacked(new ByteArrayInputStream(Arrays.copyOf(a,9))));
        reject(()->WorkingBackupEnvelope.readPacked(new ByteArrayInputStream(Arrays.copyOf(a,a.length-1))));
        reject(()->WorkingBackupEnvelope.readPacked(new ByteArrayInputStream(Arrays.copyOf(a,a.length+1))));
        var unrecognized=a.clone();unrecognized[0]^=1;
        var badHeaderStream=new ByteArrayInputStream(unrecognized);
        reject(()->WorkingBackupEnvelope.readPacked(badHeaderStream));
        check(badHeaderStream.available()>0);
        var excessive=a.clone();java.nio.ByteBuffer.wrap(excessive).putInt(6,WorkingBackupEnvelope.MAX_PLAIN+1);
        var capCheck=new ByteArrayInputStream(excessive);
        reject(()->WorkingBackupEnvelope.readPacked(capCheck));
        check(capCheck.available()>0);
        System.out.println("PASS authenticated WORK envelopes; valid, short, trailing, unknown and oversized file frames");
    }
}
