package org.glukopapa.v4.lite.working;

import java.io.IOException;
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
        System.out.println("PASS 11/11 authenticated WORK backup envelope controls");
    }
}
