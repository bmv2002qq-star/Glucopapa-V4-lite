package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import java.nio.file.*;
import java.time.Instant;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
final class FixtureBackupProof{
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static String run(Context c,String mode)throws Exception{
        var backup=new FixtureBackup(c);
        String p=TypedFixtureProof.P;Instant t=TypedFixtureProof.T;
        if("seed".equals(mode)){
            backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);
            try(var store=new TypedFixtureStore(c)){
                var svc=new FactService(store);
                var meal=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,p),TypedFixtureProof.meal(p));
                check(svc.submit(TypedFixtureProof.caller(Module.M03,p),TypedFixtureProof.injection(p,meal.receipt().factId())) instanceof FactService.Committed,"Injection");
                new SettingsFixtureStore(store).commit(p,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),t,t,SettingsFixtureStore.Fault.NONE);
                var req=new Request(new Key(p,Actor.M01,"synthetic-backup-void",0),meal.receipt().factId(),Actor.M02,Kind.MEAL,1,State.VOIDED,t.plusSeconds(1),null,null);
                check(new CorrectionFixtureStore(store).correct(Actor.M01,p,req,CorrectionFixtureStore.Fault.NONE) instanceof CorrectionFixtureStore.Committed,"Correction");
                var snap=backup.create(store);
                check(snap.revision()==4&&snap.epoch()==0&&backup.verify(store).equals(snap),"Snapshot stamp");
                new SettingsFixtureStore(store).commit(p,0,1,new SettingsFixtureStore.Values("Europe/London",null,null,null),t.plusSeconds(2),t.plusSeconds(2),SettingsFixtureStore.Fault.NONE);
                check(TypedFixtureStore.state(store.getReadableDatabase())[0]==5&&backup.verify(store).equals(snap),"Stable saved version");
                return snap.sha256();
            }
        }
        if("verify".equals(mode)){
            try(var store=new TypedFixtureStore(c)){
                var snap=backup.verify(store);
                check(snap.revision()==4&&snap.epoch()==0,"Restart verified");
                Path file=c.getNoBackupFilesDir().toPath().resolve("g0-private-backups/g0-snapshot.gpb");
                byte[] saved=Files.readAllBytes(file),bad=saved.clone();bad[bad.length-1]^=1;Files.write(file,bad);
                try{backup.verify(store);throw new AssertionError("Corrupt accepted");}catch(java.io.IOException expected){}
                check(TypedFixtureStore.state(store.getReadableDatabase())[0]==5,"Corruption no live mutation");
                Files.write(file,saved);
                check(backup.verify(store).equals(snap),"Original backup valid");
                var next=backup.create(store);
                check(next.revision()==5&&!next.sha256().equals(snap.sha256())&&backup.verify(store).equals(next),"Atomic replacement");
                return snap.sha256();
            }finally{
                backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);
            }
        }
        throw new IllegalArgumentException("Mode");
    }
}
