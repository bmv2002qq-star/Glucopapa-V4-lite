package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import java.time.Instant;
import java.util.List;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;
final class FixtureRestoreProof {
    static final String P=TypedFixtureProof.P;
    static final Instant T=TypedFixtureProof.T;
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static void unknown(FactService.Response response){TypedFixtureProof.err(response,FactService.Code.UNKNOWN_OUTCOME);}
    static String verify(TypedFixtureStore store,long epoch,long revision)throws Exception{
        var svc=new FactService(store);var caller=TypedFixtureProof.caller(Module.M02,P);
        var s=new CorrectionFixtureStore(store).current(P,epoch);
        check(s.revision()==revision&&s.facts().size()==2&&s.cgm().size()==1,"Restored facts and CGM");
        var meal=s.facts().stream().filter(f->f.kind()==Kind.MEAL).findFirst().orElseThrow();
        var injection=s.facts().stream().filter(f->f.kind()==Kind.INJECTION).findFirst().orElseThrow();
        check(meal.version()==2&&meal.state()==State.VOIDED&&((Injection)injection.payload()).payload().mealFactId().equals(meal.id()),"Corrected history and link preserved");
        var settings=new SettingsFixtureStore(store).snapshot(P,epoch);
        check(settings.effective().version()==1&&settings.effective().values().zone().equals("UTC"),"Old settings restored");
        unknown(svc.lookup(caller,new FactService.Lookup("synthetic-meal",P,0)));
        unknown(svc.lookup(caller,new FactService.Lookup("synthetic-meal",P,epoch)));
        var old=TypedFixtureProof.meal(P);
        unknown(svc.submit(caller,new FactService.Submit(old.requestId(),P,epoch,old.occurred(),old.confirmed(),old.payload())));
        var corrections=new CorrectionFixtureStore(store);
        for(long e:new long[]{0,epoch})check(corrections.lookup(Actor.M01,P,new org.glukopapa.v4.lite.correction.CorrectionCodec.Key(P,Actor.M01,"synthetic-restore-void",e)).equals(new CorrectionFixtureStore.Failure(CorrectionFixtureStore.Code.UNKNOWN_OUTCOME)),"Historical correction denied");
        check(TypedFixtureProof.count(store,"receipt")==2&&TypedFixtureProof.count(store,"correction_receipt")==1,"Original receipt counts");
        unknown(svc.lookup(caller,new FactService.Lookup("synthetic-after-backup",P,epoch)));
        unknown(svc.submit(caller,new FactService.Submit("synthetic-after-backup",P,epoch,old.occurred(),old.confirmed(),old.payload())));
        check(corrections.lookup(Actor.M01,P,new org.glukopapa.v4.lite.correction.CorrectionCodec.Key(P,Actor.M01,"synthetic-lost-correction",epoch)).equals(new CorrectionFixtureStore.Failure(CorrectionFixtureStore.Code.UNKNOWN_OUTCOME)),"Lost correction identity protected");
        check(TypedFixtureProof.count(store,"restore_request_guard")==5,"Union of saved and lost request IDs");
        // IDs are scoped by profile and actor, not globally.
        check(!RestoreRequestGuard.contains(store.getReadableDatabase(),"synthetic-p2","M02","synthetic-after-backup"),"Profile scope");
        check(!RestoreRequestGuard.contains(store.getReadableDatabase(),P,"M03","synthetic-after-backup"),"Actor scope");
        return meal.id()+":"+injection.id();
    }
    static String run(Context c,String mode)throws Exception{
        var backup=new FixtureBackup(c);
        if("seed".equals(mode)){
            backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);
            try(var store=new TypedFixtureStore(c)){
                var svc=new FactService(store);
                var m=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,P),TypedFixtureProof.meal(P));
                svc.submit(TypedFixtureProof.caller(Module.M03,P),TypedFixtureProof.injection(P,m.receipt().factId()));
                var u=new UnifiedFixture(store);
                u.append(new Source(P,"synthetic-cgm",true),0,List.of(new Raw("synthetic-r",new BigDecimal("180"),Unit.MG_DL,T,null)),T,false);
                var settings=new SettingsFixtureStore(store);
                settings.commit(P,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),T,T,SettingsFixtureStore.Fault.NONE);
                var req=new Request(new org.glukopapa.v4.lite.correction.CorrectionCodec.Key(P,Actor.M01,"synthetic-restore-void",0),m.receipt().factId(),Actor.M02,Kind.MEAL,1,State.VOIDED,T.plusSeconds(1),null,null);
                check(new CorrectionFixtureStore(store).correct(Actor.M01,P,req,CorrectionFixtureStore.Fault.NONE) instanceof CorrectionFixtureStore.Committed,"Seed correction");
                var saved=backup.create(store);check(saved.revision()==5,"Saved revision");
                settings.commit(P,0,1,new SettingsFixtureStore.Values("Europe/London",null,null,null),T.plusSeconds(2),T.plusSeconds(2),SettingsFixtureStore.Fault.NONE);
                var original=TypedFixtureProof.meal(P);
                var lost=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,P),new FactService.Submit("synthetic-after-backup",P,0,original.occurred(),original.confirmed(),original.payload()));
                var lostReq=new Request(new org.glukopapa.v4.lite.correction.CorrectionCodec.Key(P,Actor.M01,"synthetic-lost-correction",0),lost.receipt().factId(),Actor.M02,Kind.MEAL,1,State.VOIDED,T.plusSeconds(3),null,null);
                check(new CorrectionFixtureStore(store).correct(Actor.M01,P,lostReq,CorrectionFixtureStore.Fault.NONE) instanceof CorrectionFixtureStore.Committed,"Post-backup correction");
                check(TypedFixtureProof.count(store,"restore_request_guard")==0,"Guard initially empty");
                // Swap selected backup for a newer one without changing the live stamp, then require denial.
                var root=c.getNoBackupFilesDir().toPath().resolve("g0-private-backups/g0-snapshot.gpb");
                byte[] oldPackage=java.nio.file.Files.readAllBytes(root);
                var replacement=backup.create(store);
                check(!replacement.equals(saved),"Different package");
                try{FixtureRestore.restore(store,backup,saved,8,0,FixtureRestore.Fault.NONE);throw new AssertionError("Changed backup accepted");}
                catch(IllegalStateException e){check(e.getMessage().equals("Restore backup changed"),"Wrong backup error");}
                check(TypedFixtureStore.state(store.getReadableDatabase())[0]==8&&TypedFixtureProof.count(store,"restore_request_guard")==0,"No mutation on changed backup");
                java.nio.file.Files.write(root,oldPackage);
                var before=new CorrectionFixtureStore(store).current(P,0);
                var beforeSettings=settings.snapshot(P,0);
                for(var fault:List.of(FixtureRestore.Fault.AFTER_DELETE,FixtureRestore.Fault.AFTER_COPY,FixtureRestore.Fault.AFTER_STATE)){
                    try{FixtureRestore.restore(store,backup,saved,8,0,fault);throw new AssertionError("Fault missing");}
                    catch(IllegalStateException e){check(e.getMessage().startsWith("Injected restore"),"Unexpected rollback "+e);}
                    check(new CorrectionFixtureStore(store).current(P,0).equals(before)&&settings.snapshot(P,0).equals(beforeSettings),"Rollback preserved live state");
                    check(TypedFixtureProof.count(store,"restore_request_guard")==0,"Guard rollback");
                }
                try{FixtureRestore.restore(store,backup,saved,5,0,FixtureRestore.Fault.NONE);throw new AssertionError("Stale accepted");}catch(IllegalStateException e){check(e.getMessage().contains("stale"),"Wrong stale error");}
                check(FixtureRestore.restore(store,backup,saved,8,0,FixtureRestore.Fault.NONE).equals(new FixtureRestore.Stamp(9,1)),"Restored generation");
                return verify(store,1,9);
            }
        }
        if("verify".equals(mode)){
            try(var store=new TypedFixtureStore(c)){
                var saved=backup.verify(store);
                String id=verify(store,1,9);
                check(FixtureRestore.restore(store,backup,saved,9,1,FixtureRestore.Fault.NONE).equals(new FixtureRestore.Stamp(10,2)),"Repeated restore monotonic");
                check(verify(store,2,10).equals(id),"Repeated restored identity");
                return id;
            }finally{backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);}
        }
        throw new IllegalArgumentException("Mode");
    }
}
