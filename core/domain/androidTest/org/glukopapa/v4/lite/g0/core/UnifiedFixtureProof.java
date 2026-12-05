package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.core.FactService.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;

final class UnifiedFixtureProof{
    static final String P=TypedFixtureProof.P;
    static final Instant T=TypedFixtureProof.T;
    static final Source SRC=new Source(P,"synthetic-cgm",true);
    static final Source OTHER=new Source("synthetic-p2","synthetic-cgm",false);
    static Raw raw(String id,String n){return new Raw("synthetic-"+id,n==null?null:new BigDecimal(n),Unit.MG_DL,T,null);}
    static void check(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    static String verify(TypedFixtureStore store)throws Exception{
        var u=new UnifiedFixture(store);var s=u.snapshot(P,0);
        check(s.revision()==5&&s.epoch()==0&&s.facts().size()==2&&s.cgm().size()==2&&!s.realHistoryProven(),"Unified stamp");
        check(s.facts().get(0).revision()==1&&s.facts().get(1).revision()==4&&s.cgm().get(0).revision()==2&&s.cgm().get(1).revision()==3,"Interleaved revisions");
        var m=s.facts().get(0);var i=s.facts().get(1);
        check(m.meal().items().size()==1&&m.meal().totals().carbsG().compareTo(new BigDecimal("0.123456789"))==0&&m.meal().totals().proteinG()==null,"Typed payload");
        check(i.injection().mealFactId().equals(m.id()),"Explicit link");
        check(s.cgm().get(0).reading().normalizedMmolL().compareTo(BigDecimal.TEN)==0&&s.cgm().get(1).reading().normalizedMmolL()==null,"CGM quality");
        var other=u.snapshot("synthetic-p2",0);
        check(other.facts().isEmpty()&&other.cgm().size()==1&&other.cgm().get(0).revision()==5,"Scoped snapshot");
        var svc=new FactService(store);
        var r=(Committed)svc.lookup(TypedFixtureProof.caller(Module.M02,P),new Lookup("synthetic-meal",P,0));
        check(r.receipt().factId().equals(m.id())&&r.revision()==1,"Original receipt preserved");
        check(u.append(SRC,0,List.of(raw("one","180")),T.plusSeconds(1),false).get(0).disposition()==Disposition.DUPLICATE,"Repeat");
        check(u.append(SRC,0,List.of(raw("one","181")),T.plusSeconds(1),false).get(0).disposition()==Disposition.CONFLICT,"Conflict");
        check(u.snapshot(P,0).equals(s),"No change");
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    /** Reconstruct the pre-correction synthetic schema for migration tests only. */
    static void removeCorrectionSchema(android.database.sqlite.SQLiteDatabase db){
        var names=new java.util.ArrayList<String>();
        try(var cursor=db.rawQuery("SELECT name FROM sqlite_master WHERE type='trigger'",null)){
            while(cursor.moveToNext())names.add(cursor.getString(0));
        }
        for(String name:names){
            if(!name.matches("[A-Za-z0-9_]+"))throw new IllegalStateException("Unexpected trigger name");
            db.execSQL("DROP TRIGGER "+name);
        }
        db.execSQL("DROP TABLE restore_request_guard");
        db.execSQL("DROP TABLE settings_history");
        db.execSQL("DROP TABLE correction_receipt");
        db.execSQL("DROP TABLE correction_history");
    }
    static String run(Context c,String mode)throws Exception{
        if("seed".equals(mode)){
            c.deleteDatabase(TypedFixtureStore.DB);
            // Reconstruct exact prior v1 schema: only the v2 table is removed and user_version reset.
            Committed old;
            try(var store=new TypedFixtureStore(c)){
                old=(Committed)new FactService(store).submit(TypedFixtureProof.caller(Module.M02,P),TypedFixtureProof.meal(P));
                var db=store.getWritableDatabase();removeCorrectionSchema(db);db.execSQL("DROP TABLE cgm_reading");db.setVersion(1);
            }
            try(var store=new TypedFixtureStore(c)){
                var svc=new FactService(store);var u=new UnifiedFixture(store);
                check(store.getWritableDatabase().getVersion()==5&&u.snapshot(P,0).revision()==1,"Migration");
                check(svc.lookup(TypedFixtureProof.caller(Module.M02,P),new Lookup("synthetic-meal",P,0)).equals(old),"Migration receipt");
                try{u.append(SRC,0,List.of(raw("one","180")),T,true);throw new AssertionError("No rollback");}
                catch(IllegalStateException e){check("Injected unified rollback".equals(e.getMessage()),"Wrong failure");}
                check(u.snapshot(P,0).revision()==1&&u.snapshot(P,0).cgm().isEmpty(),"Atomic rollback");
                u.append(SRC,0,List.of(raw("one","180"),raw("missing",null)),T,false);
                var i=(Committed)svc.submit(TypedFixtureProof.caller(Module.M03,P),TypedFixtureProof.injection(P,old.receipt().factId()));
                check(i.revision()==4,"Shared revision");
                u.append(OTHER,0,List.of(raw("other","180")),T,false);
                return verify(store);
            }
        }
        if("verify".equals(mode)){
            try(var store=new TypedFixtureStore(c)){
                String hash=verify(store);var u=new UnifiedFixture(store);
                store.getWritableDatabase().execSQL("UPDATE state SET epoch=1 WHERE id=1");
                try{u.snapshot(P,0);throw new AssertionError("Old snapshot accepted");}catch(UnifiedFixture.EpochChanged expected){}
                try{u.append(SRC,0,List.of(raw("one","180")),T,false);throw new AssertionError("Old write accepted");}catch(UnifiedFixture.EpochChanged expected){}
                check(u.snapshot(P,1).facts().isEmpty()&&u.snapshot(P,1).cgm().isEmpty(),"No old epoch data");
                return hash;
            }finally{c.deleteDatabase(TypedFixtureStore.DB);}
        }
        throw new IllegalArgumentException("Mode");
    }
}
