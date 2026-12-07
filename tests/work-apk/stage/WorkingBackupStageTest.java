package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

public final class WorkingBackupStageTest {
    private static void check(boolean b){if(!b)throw new AssertionError("Stage cleanup scope");}
    public static void main(String[] args) throws Exception {
        Path fixture=Files.createTempDirectory("gp4stage-test");
        try {
            var stage=WorkingBackupStage.ensure(fixture);
            var outside=Files.writeString(fixture.resolve("core.sqlite"),"unrelated");
            var generated=Files.createTempFile(stage,"copy-",".sqlite");
            var side=Files.writeString(Path.of(generated+"-wal"),"stale");
            var lookalike=Files.writeString(stage.resolve("copy-not-an-id.sqlite"),"unrelated");
            var encrypted=Files.writeString(stage.resolve("original-5.gp4w"),"unrelated");
            var alias=Files.createSymbolicLink(stage.resolve("preview-1.sqlite"),outside);
            var directory=Files.createDirectory(stage.resolve("preview-2.sqlite"));
            var inside=Files.writeString(directory.resolve("keep"),"unrelated");
            WorkingBackupStage.discardAbandoned(stage);
            check(!Files.exists(generated));check(!Files.exists(side));
            check(!Files.exists(alias,java.nio.file.LinkOption.NOFOLLOW_LINKS));
            check(Files.exists(outside));check(Files.exists(lookalike));check(Files.exists(encrypted));
            check(Files.exists(inside));
            anUnsafeStageFails(fixture,stage);
            System.out.println("PASS stage removes generated files/sidecars and only unlinks symlinks; database, archive and unrelated paths untouched");
        } finally {
            try(var paths=Files.walk(fixture)){
                for(var p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);
            }
        }
    }
    private static void anUnsafeStageFails(Path root,Path stage) throws Exception {
        var other=Files.createDirectory(root.resolve("outside"));
        var kept=Files.writeString(other.resolve("preview-9.sqlite"),"unrelated");
        var unsafe=Files.createSymbolicLink(root.resolve("alias"),other);
        try{WorkingBackupStage.discardAbandoned(unsafe);throw new AssertionError("Symlink directory accepted");}
        catch(IOException expected){check(Files.exists(kept));}
    }
}
