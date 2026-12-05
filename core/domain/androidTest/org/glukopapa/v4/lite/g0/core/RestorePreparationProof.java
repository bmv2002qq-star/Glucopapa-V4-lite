package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.time.Instant;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
final class RestorePreparationProof{
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static String run(Context c)throws Exception{
        var backup=new FixtureBackup(c);backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);
        try(var live=new TypedFixtureStore(c)){
            var svc=new FactService(live);String p=TypedFixtureProof.P;Instant t=TypedFixtureProof.T;
            backup.create(live);
            var meal=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,p),TypedFixtureProof.meal(p));
            var before=FixtureRestorePreparation.prepare(backup,live);
            check(before.source().revision()==0&&before.liveRevision()==1&&before.nextRevision()==2&&before.nextEpoch()==1&&before.createReceipts()==0,"Before-write candidate");
            check(FixtureRestorePreparation.matchesLive(before,live),"Fresh plan");
            var injection=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M03,p),TypedFixtureProof.injection(p,meal.receipt().factId()));
            check(!FixtureRestorePreparation.matchesLive(before,live),"Stale plan");
            var req=new Request(new Key(p,Actor.M01,"synthetic-restore-void",0),meal.receipt().factId(),Actor.M02,Kind.MEAL,1,State.VOIDED,t.plusSeconds(1),null,null);
            var correction=(CorrectionFixtureStore.Committed)new CorrectionFixtureStore(live).correct(Actor.M01,p,req,CorrectionFixtureStore.Fault.NONE);
            backup.create(live);
            new SettingsFixtureStore(live).commit(p,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),t,t,SettingsFixtureStore.Fault.NONE);
            var after=FixtureRestorePreparation.prepare(backup,live);
            check(after.source().revision()==3&&after.liveRevision()==4&&after.nextRevision()==5&&after.nextEpoch()==1&&after.meals()==1&&after.injections()==1&&after.voided()==1&&after.createReceipts()==2&&after.correctionReceipts()==1,"After-write candidate");
            try(var candidate=backup.extract(live);var db=SQLiteDatabase.openDatabase(candidate.path().toString(),null,SQLiteDatabase.OPEN_READWRITE|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
                RestoreReceiptAudit.verify(db,3,0);
                db.execSQL("UPDATE receipt SET digest=? WHERE fact_id=?",new Object[]{"a".repeat(64),meal.receipt().factId()});
                try{RestoreReceiptAudit.verify(db,3,0);throw new AssertionError("Bad original digest accepted");}catch(IllegalStateException expected){check(expected.getMessage().equals("Create receipt digest"),"Wrong rejection");}
            }
            try(var candidate=backup.extract(live);var db=SQLiteDatabase.openDatabase(candidate.path().toString(),null,SQLiteDatabase.OPEN_READWRITE|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
                db.execSQL("DROP TRIGGER correction_receipt_no_update");
                db.execSQL("UPDATE correction_receipt SET digest=?",new Object[]{"b".repeat(64)});
                try{RestoreReceiptAudit.verify(db,3,0);throw new AssertionError("Bad correction digest accepted");}catch(IllegalStateException expected){check(expected.getMessage().equals("Correction receipt digest"),"Wrong correction rejection");}
            }
            check(FixtureRestorePreparation.prepare(backup,live).equals(after),"Candidate mutation cannot change backup");
            check(svc.lookup(TypedFixtureProof.caller(Module.M02,p),new FactService.Lookup(meal.receipt().key().requestId(),p,0)).equals(meal),"Original receipt intact");
            check(svc.lookup(TypedFixtureProof.caller(Module.M03,p),new FactService.Lookup(injection.receipt().key().requestId(),p,0)).equals(injection),"Injection receipt intact");
            check(new CorrectionFixtureStore(live).lookup(Actor.M01,p,req.key()).equals(correction),"Correction receipt intact");
            check(TypedFixtureStore.state(live.getReadableDatabase())[0]==4,"Live not mutated");
            return "before/after candidate; monotonic generation; stale plan; receipt digests; live unchanged";
        }finally{backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);}
    }
}
