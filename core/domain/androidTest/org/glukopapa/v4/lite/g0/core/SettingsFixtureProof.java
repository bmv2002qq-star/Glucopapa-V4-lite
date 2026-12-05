package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.sqlite.SQLiteConstraintException;
import java.time.Instant;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.g0.core.SettingsFixtureStore.*;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
final class SettingsFixtureProof{
    private static final String P="synthetic-p1",Q="synthetic-p2";
    private static final Instant T=Instant.parse("2026-01-01T01:00:00Z");
    private static final Values A=new Values("UTC",new BigDecimal("1.25"),null,new BigDecimal("2"));
    private static final Values B=new Values("Europe/London",null,null,new BigDecimal("3.0"));
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static void deny(Runnable action){
        try{action.run();throw new AssertionError("Expected immutable settings denial");}
        catch(SQLiteConstraintException expected){}
    }
    static String digest(Snapshot s)throws Exception{
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    static String run(Context c,String mode)throws Exception{
        if("seed".equals(mode)){
            c.deleteDatabase(TypedFixtureStore.DB);
            FactService.Committed old;
            try(var store=new TypedFixtureStore(c)){
                old=(FactService.Committed)new FactService(store).submit(TypedFixtureProof.caller(Module.M02,P),TypedFixtureProof.meal(P));
                // Reconstruct v3 without settings, preserving all facts and receipt tables.
                var db=store.getWritableDatabase();
                db.execSQL("DROP TABLE restore_request_guard");db.execSQL("DROP TABLE settings_history");db.setVersion(3);
            }
            try(var store=new TypedFixtureStore(c)){
                var settings=new SettingsFixtureStore(store);var db=store.getWritableDatabase();
                check(db.getVersion()==5,"v3 to v5");
                check(settings.snapshot(P,0).effective()==null&&settings.snapshot(P,0).revision()==1,"No implicit defaults");
                check(new FactService(store).lookup(TypedFixtureProof.caller(Module.M02,P),new FactService.Lookup(old.receipt().key().requestId(),P,0)).equals(old),"Original receipt");
                for(var fault:new Fault[]{Fault.AFTER_HISTORY,Fault.AFTER_REVISION}){
                    try{settings.commit(P,0,0,A,T,T,fault);throw new AssertionError("Missing rollback");}
                    catch(IllegalStateException expected){check(expected.getMessage().startsWith("Injected settings"),"Unexpected failure");}
                    check(settings.snapshot(P,0).effective()==null&&settings.snapshot(P,0).revision()==1,"Atomic rollback");
                }
                var a=settings.commit(P,0,0,A,T,T,Fault.NONE);
                check(a.status()==Status.COMMITTED&&a.snapshot().effective().version()==1&&a.snapshot().revision()==2,"First version");
                check(settings.commit(P,0,0,B,T,T,Fault.NONE).status()==Status.CONFLICT,"Stale version");
                check(settings.commit(P,0,1,A,T,T,Fault.NONE).status()==Status.UNCHANGED&&settings.snapshot(P,0).revision()==2,"No-op");
                check(settings.commit(P,0,1,B,T.minusSeconds(1),T,Fault.NONE).status()==Status.CONFLICT,"Backdated confirmation");
                try{settings.commit(P,0,1,B,T.plusSeconds(1),T,Fault.NONE);throw new AssertionError("Future settings accepted");}
                catch(IllegalArgumentException expected){}
                check(settings.commit(Q,0,0,new Values("UTC",null,null,null),T,T,Fault.NONE).snapshot().revision()==3,"Other profile");
                var next=settings.commit(P,0,1,B,T.plusSeconds(1),T.plusSeconds(1),Fault.NONE);
                check(next.status()==Status.COMMITTED&&next.snapshot().revision()==4&&next.snapshot().effective().version()==2,"Second version");
                check(next.snapshot().effective().values().targetMmolL()==null&&next.snapshot().effective().values().carbsGPerUnit()==null,"Unknown preserved");
                deny(()->db.execSQL("UPDATE settings_history SET zone='UTC' WHERE profile='synthetic-p1'"));
                deny(()->db.execSQL("DELETE FROM settings_history WHERE profile='synthetic-p1'"));
                deny(()->db.execSQL("INSERT INTO settings_history VALUES('synthetic-p1',0,4,5,'2026-01-01T01:00:02Z','UTC',NULL,NULL,NULL)"));
                try(var q=db.rawQuery("SELECT COUNT(*) FROM settings_history WHERE profile=?",new String[]{P})){check(q.moveToFirst()&&q.getInt(0)==2,"History immutable");}
                var facts=new UnifiedFixture(store).snapshot(P,0);
                check(facts.revision()==4&&facts.facts().size()==1&&facts.facts().get(0).id().equals(old.receipt().factId()),"Shared revision and unchanged facts");
                return digest(settings.snapshot(P,0));
            }
        }
        if("verify".equals(mode)){
            try(var store=new TypedFixtureStore(c)){
                var settings=new SettingsFixtureStore(store);var s=settings.snapshot(P,0);
                check(s.effective().version()==2&&s.revision()==4&&s.effective().values().equals(B),"Restart current");
                check(settings.snapshot(Q,0).effective().version()==1&&settings.snapshot(Q,0).effective().values().targetMmolL()==null,"Profile isolation");
                String hash=digest(s);
                store.getWritableDatabase().execSQL("UPDATE state SET epoch=1 WHERE id=1");
                check(settings.commit(P,0,2,A,T,T,Fault.NONE).status()==Status.EPOCH_CHANGED,"Old epoch write");
                try{settings.snapshot(P,0);throw new AssertionError("Old epoch read");}catch(UnifiedFixture.EpochChanged expected){}
                check(settings.snapshot(P,1).effective()==null,"No previous epoch default");
                return hash;
            }finally{c.deleteDatabase(TypedFixtureStore.DB);}
        }
        throw new IllegalArgumentException("Mode");
    }
}
