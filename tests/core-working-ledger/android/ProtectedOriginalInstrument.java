package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Separate disposable ledger, no installed owner application or real data. */
public final class ProtectedOriginalInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void require(boolean pass,String detail){if(!pass)throw new AssertionError(detail);}
    @Override public void onStart(){
        var out=new Bundle();
        var c=getTargetContext();
        var phrase="Temporary fixture retained backup".toCharArray();
        try {
            require(Build.VERSION.SDK_INT==36 && "ranchu".equals(Build.HARDWARE) &&
                "org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Disposable probe only");
            var folder=Files.createDirectories(c.getNoBackupFilesDir().toPath().resolve("pre-restore-ledger"));
            try(var list=Files.list(folder)){require(list.findAny().isEmpty(),"Clean backup directory required");}
            try(var ledger=new CoreFactLedger(c)){
                ledger.initializeProfile("p");require(ledger.head("p").revision()==0,"Empty fixture only");
                var backup=new WorkingLedgerBackup(c,ledger);
                var writer=new ConfirmedFactWriter(ledger);
                var scope=new ConfirmedFactWriter.VerifiedScope("p",0,ConfirmedFactWriter.Role.M02);
                var line=new FactCodec.MealLine("r","atomic-archive-fixture","fixture","v1",FactCodec.Unit.G,
                    BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null));
                var food=new FactCodec.Meal(List.of(line),null);
                var now=Instant.now();
                var older=now.minus(java.time.Duration.ofDays(2));
                writer.confirmMeal(scope,"archive-first",older,now,food);
                byte[] incoming=backup.create("p",phrase);
                byte[] exact=incoming.clone();
                var previous=ProtectedOriginalFile.publish(folder,incoming);
                var abandoned=Files.createTempFile(folder,".pending-original-",".part");
                Files.write(abandoned,new byte[]{1,2,3});
                Files.setLastModifiedTime(abandoned,FileTime.from(Instant.now().plusSeconds(3600)));
                var restore=new WorkingLedgerRestore(c,ledger);
                require(Arrays.equals(restore.verifiedOriginal("p",phrase),exact),"Abandoned transfer shadows previous original");
                writer.confirmMeal(scope,"archive-second",now,now,food);
                var accepted=restore.prepare(incoming,"p",phrase);
                var restored=restore.confirm(accepted,phrase);
                require(restored.restoredRevision()==1&&restored.newEpoch()==1,"Unexpected restore outcome");
                var sourceRange=backup.preview(incoming,"p",phrase);
                require(older.equals(sourceRange.oldest()) && older.equals(sourceRange.latest()),"Input period was not exact");
                require(Arrays.equals(Files.readAllBytes(previous),exact)&&Arrays.equals(incoming,exact),"Previous or incoming copy changed");
                var latest=restore.verifiedOriginal("p",phrase);
                var latestPreview=backup.preview(latest,"p",phrase);
                require(latestPreview.revision()==2&&older.equals(latestPreview.oldest())&&now.equals(latestPreview.latest()),
                    "Protected original did not retain both dates");
                require(Arrays.equals(latest,Files.readAllBytes(folder.resolve(restored.protectedOriginalName()))),"Different durable copy returned");
                try(var files=Files.list(folder)){
                    require(files.filter(p->p.getFileName().toString().startsWith(".pending-original-")).count()==1,
                        "The successful publication should not leave a staging file");
                }
                var blocked=Files.createTempFile(folder,"blocked-",".tmp");
                try {ProtectedOriginalFile.publish(blocked,exact);throw new AssertionError("A non-directory was accepted");}
                catch(IOException expected){require(backup.preview(restore.verifiedOriginal("p",phrase),"p",phrase).revision()==2,"Failure disturbed published copy");}
            }
            out.putString("result","PASS");
            out.putString("detail","Abandoned stage cannot hide previous archive; live replacement leaves an exact protected original; source unchanged; unavailable destination rejected");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);
        } finally {Arrays.fill(phrase,'\u0000');}
    }
}
