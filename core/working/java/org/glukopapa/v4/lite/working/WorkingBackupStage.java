package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Only abandoned intermediates in the private backup cache are eligible for unlinking. */
final class WorkingBackupStage {
    static final Object LOCK=new Object();
    private static final Pattern INTERMEDIATE=Pattern.compile(
        "(?:copy|preview)-[0-9]{1,20}\\.sqlite(?:-journal|-wal|-shm)?");
    private WorkingBackupStage() {}

    static Path ensure(Path cache) throws IOException {
        var stage=cache.resolve("core-backup-stage");
        Files.createDirectories(stage);
        if(!Files.isDirectory(stage,LinkOption.NOFOLLOW_LINKS))throw new IOException("Unsafe backup cache");
        return stage;
    }

    static void discardAbandoned(Path stage) throws IOException {
        if(!Files.exists(stage,LinkOption.NOFOLLOW_LINKS))return;
        if(!Files.isDirectory(stage,LinkOption.NOFOLLOW_LINKS))throw new IOException("Unsafe backup cache");
        try(var files=Files.newDirectoryStream(stage)) {
            for(var p:files) {
                if(!INTERMEDIATE.matcher(p.getFileName().toString()).matches())continue;
                if(Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(p))
                    Files.deleteIfExists(p);
            }
        }
    }
}
