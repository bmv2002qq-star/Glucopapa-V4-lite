package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Dedicated synthetic process; never added to the CORE APK. */
public final class FixtureStageRecovery extends Instrumentation {
    private String step;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);step=args==null?"":args.getString("fixture","");
        if(!List.of("GP4STAGE_SEED","GP4STAGE_CHECK").contains(step)) {finish(Activity.RESULT_CANCELED,new Bundle());return;}
        start();
    }
    @Override public void onStart() {
        var c=getTargetContext();
        var out=new Bundle();
        char[] key="FixtureBackupOnly2026".toCharArray();
        try {
            if(Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE)
              || !"org.glukopapa.v4.lite.core".equals(c.getPackageName()))throw new IllegalStateException("Disposable emulator only");
            var dir=WorkingBackupStage.ensure(c.getCacheDir().toPath());
            var stale=dir.resolve("copy-404.sqlite");var side=dir.resolve("copy-404.sqlite-wal");
            var preview=dir.resolve("preview-505.sqlite");
            var keep=dir.resolve("unrelated-marker");
            var recovery=Files.createDirectories(c.getNoBackupFilesDir().toPath().resolve("pre-restore-ledger"));
            var protectedCopy=recovery.resolve("original-123.gp4w");
            try(var ledger=new CoreFactLedger(c)) {
                var p="local-owner";var head=ledger.head(p);
                var backup=new WorkingLedgerBackup(c,ledger);
                if(step.equals("GP4STAGE_SEED")) {
                    // The direct constructor only checks the directory; create the residuals after all normal backup operations.
                    if(head==null || head.revision()!=0 || Files.exists(protectedCopy))
                        throw new IllegalStateException("Empty fixture required");
                    var t=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
                    var line=new FactCodec.MealLine("r","stagefixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                        new FactCodec.Nutrients(null,null,null,null));
                    var who=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M02);
                    var receipt=new ConfirmedFactWriter(ledger).confirmMeal(who,"stage-survival",t,t,new FactCodec.Meal(List.of(line),null));
                    if(receipt.revision()!=1)throw new IllegalStateException("Fixture fact missing");
                    Files.write(protectedCopy,backup.create(p,key));
                    Files.write(keep,"unrelated-fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    ledger.getWritableDatabase().execSQL("VACUUM INTO ?",new Object[]{stale.toString()});
                    Files.copy(stale,preview);
                    Files.write(side,"synthetic sidecar".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    if(!Files.exists(stale) || !Files.exists(side) || !Files.exists(preview))
                        throw new IllegalStateException("No abandoned fixture");
                    var ready=new Bundle();ready.putString("stage","GP4STAGE_READY");sendStatus(1,ready);
                    new java.util.concurrent.CountDownLatch(1).await();
                    throw new IllegalStateException("Host should force-stop the fixture");
                }
                if(Files.exists(stale) || Files.exists(side) || Files.exists(preview))
                    throw new IllegalStateException("Startup left staging files");
                if(!java.util.Arrays.equals(Files.readAllBytes(keep),"unrelated-fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8)) || head==null || head.revision()!=1)
                    throw new IllegalStateException("Old journal or unrelated file changed");
                var bytes=Files.readAllBytes(protectedCopy);
                var archived=backup.preview(bytes,p,key);
                if(archived.revision()!=1 || archived.meals()!=1 || archived.injections()!=0)
                    throw new IllegalStateException("Protected original invalid");
            }
            out.putString("result","PASS");finish(Activity.RESULT_OK,out);
        } catch(Throwable e) {
            out.putString("result","FAIL");out.putString("phase",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);
        } finally {Arrays.fill(key,'\u0000');}
    }
}
