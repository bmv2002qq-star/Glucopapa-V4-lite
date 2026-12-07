package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.util.Arrays;

/** Test-only process. Its stdout must be a pipe to the disposable in-memory comparator. */
public final class FixtureArchivePipe {
    public static void main(String[] args) throws IOException {
        if(args.length!=1 || !("pack".equals(args[0]) || "unpack".equals(args[0])))
            throw new IOException("Fixture archive mode");
        boolean pack="pack".equals(args[0]);
        int max=pack?WorkingBackupEnvelope.MAX_PLAIN:WorkingBackupEnvelope.MAX_PACKED;
        var input=System.in.readNBytes(max+1);
        char[] pass="FixtureBackupOnly2026".toCharArray();
        byte[] output=null;
        try {
            output=pack?WorkingBackupEnvelope.pack(input,pass):WorkingBackupEnvelope.unpack(input,pass);
            System.out.write(output);System.out.flush();
        } finally {
            Arrays.fill(input,(byte)0);Arrays.fill(pass,'\u0000');if(output!=null)Arrays.fill(output,(byte)0);
        }
    }
}
