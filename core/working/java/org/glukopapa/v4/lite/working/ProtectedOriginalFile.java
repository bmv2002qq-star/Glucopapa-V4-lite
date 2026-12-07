package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;

/** Publishes an already verified encrypted backup only after exact read-back and file sync. */
final class ProtectedOriginalFile {
    private ProtectedOriginalFile(){}

    static Path publish(Path directory,byte[] encrypted) throws IOException {
        if(encrypted==null || encrypted.length==0 || encrypted.length>WorkingBackupEnvelope.MAX_PACKED)
            throw new IOException("Protected original size");
        var target=directory.resolve("original-"+UUID.randomUUID()+".gp4w");
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS))throw new IOException("Name collision");
        var stage=Files.createTempFile(directory,".pending-original-",".part");
        boolean moved=false,committed=false;
        try {
            Files.write(stage,encrypted,StandardOpenOption.TRUNCATE_EXISTING);
            try(var file=FileChannel.open(stage,StandardOpenOption.WRITE)){file.force(true);}
            byte[] reread;
            try(var input=Files.newInputStream(stage,LinkOption.NOFOLLOW_LINKS)){
                reread=input.readNBytes(encrypted.length+1);
            }
            try{if(!MessageDigest.isEqual(reread,encrypted))throw new IOException("Protected original bytes differ");}
            finally{Arrays.fill(reread,(byte)0);}
            // No fallback to visible streaming writes: any unsupported atomic move stops restoration.
            Files.move(stage,target,StandardCopyOption.ATOMIC_MOVE);
            moved=true;
            try(var folder=FileChannel.open(directory,StandardOpenOption.READ)){folder.force(true);}
            committed=true;return target;
        } finally {
            if(!moved)Files.deleteIfExists(stage);
            else if(!committed)Files.deleteIfExists(target);
        }
    }
}
