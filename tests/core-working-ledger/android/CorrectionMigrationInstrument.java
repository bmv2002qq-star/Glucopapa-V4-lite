package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Bundle;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class CorrectionMigrationInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String phase){if(!ok)throw new AssertionError(phase);}
    private static String scalar(SQLiteDatabase db,String sql,String... args) {
        try(var cursor=db.rawQuery(sql,args)){check(cursor.moveToFirst(),"No row");return cursor.getString(0);}
    }
    private static final class Upgrade extends SQLiteOpenHelper {
        private final Context c;private final boolean inject;
        Upgrade(Context c,boolean inject){super(c,CoreFactLedger.DB,null,2);this.c=c;this.inject=inject;}
        @Override public void onConfigure(SQLiteDatabase d){d.setForeignKeyConstraintsEnabled(true);}
        @Override public void onCreate(SQLiteDatabase d){throw new IllegalStateException("Expected seeded V1");}
        @Override public void onUpgrade(SQLiteDatabase db,int old,int newer){
            check(old==1 && newer==2,"Upgrade direction");
            try(var source=c.getAssets().open(WorkingCorrectionMigration.ASSET)){
                if(!inject){WorkingCorrectionMigration.apply(db,source);return;}
                var sql=new String(source.readNBytes(32_768),StandardCharsets.UTF_8);
                int cut=sql.indexOf("-- @statement");
                check(cut>0,"Missing fixture marker");
                // Run a real first DDL, then fail the next statement in the same SQLiteOpenHelper transaction.
                var interrupted=sql.substring(0,cut)+"-- @statement\nCREATE TABLE core_correction_event (duplicate_id INT);";
                try(var in=new ByteArrayInputStream(interrupted.getBytes(StandardCharsets.UTF_8))){
                    WorkingCorrectionMigration.apply(db,in);
                }
            }catch(IOException e){throw new IllegalStateException("Schema asset",e);}
        }
    }
    private static void rejected(Runnable write) {
        try{write.run();throw new AssertionError("Illegal write accepted");}
        catch(android.database.sqlite.SQLiteConstraintException expected){}
    }
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        try{
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Isolated probe only");
            String profile="fixture";
            var tm=Instant.parse("2026-01-02T12:00:00Z");
            CoreFactLedger.Receipt meal,shot;
            try(var original=new CoreFactLedger(c)){
                check(original.initializeProfile(profile),"Empty profile");
                var writer=new ConfirmedFactWriter(original);
                var line=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                meal=writer.confirmMeal(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02),
                    "create-meal",tm,tm,new FactCodec.Meal(List.of(line),null));
                shot=writer.confirmInjection(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M03),
                    "create-injection",tm,tm,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
                check(shot.revision()==2 && original.getReadableDatabase().getVersion()==1,"V1 with two linked facts");
            }
            try(var fail=new Upgrade(c,true)){
                fail.getWritableDatabase();
                throw new AssertionError("The injected DDL did not fail");
            }catch(android.database.sqlite.SQLiteException expected){
                check(expected.getMessage()!=null && expected.getMessage().contains("already exists"),"Expected second DDL failure");
            }
            try(var reopened=new CoreFactLedger(c)){
                var db=reopened.getReadableDatabase();
                check(db.getVersion()==1 && "0".equals(scalar(db,"SELECT count(*) FROM sqlite_master WHERE name LIKE 'core_correction_%'")),
                    "Partial DDL rolled back");
                check(shot.digest().equals(reopened.lookup(new CoreFactLedger.Scope(profile,"M03",0,"create-injection")).digest()),
                    "V1 receipt after rollback");
            }
            try(var candidate=new Upgrade(c,false)){
                var d=candidate.getWritableDatabase();
                check(d.getVersion()==2 && "0".equals(scalar(d,"SELECT count(*) FROM core_correction_event")),"Empty V2 correction history");
                check("2".equals(scalar(d,"SELECT revision FROM core_profile WHERE profile_id=?",profile)),"Base revision unchanged");
                check(meal.factId().equals(scalar(d,"SELECT meal_fact_id FROM core_fact WHERE fact_id=?",shot.factId())),"Exact linked fact");
                check(meal.digest().equals(scalar(d,"SELECT request_digest FROM core_fact WHERE fact_id=?",meal.factId())),"Original receipt unchanged");
                var insert="INSERT INTO core_correction_event(profile_id,fact_id,fact_version,epoch,sequence,owner,kind,state,confirmed_at_utc) "
                    +"VALUES(?,?,?,0,1,?,?,'VOIDED',?)";
                rejected(()->d.execSQL(insert,new Object[]{profile,meal.factId(),2,"M03","INJECTION",tm.toString()}));
                rejected(()->d.execSQL(insert,new Object[]{profile,meal.factId(),3,"M02","MEAL",tm.toString()}));
                d.execSQL(insert,new Object[]{profile,meal.factId(),2,"M02","MEAL",tm.toString()});
                var insertReceipt="INSERT INTO core_correction_receipt VALUES(?,0,?,?,?,2,?)";
                rejected(()->d.execSQL(insertReceipt,new Object[]{profile,"M03","correction",meal.factId(),"a".repeat(64)}));
                rejected(()->d.execSQL(insertReceipt,new Object[]{profile,"M02","create-meal",meal.factId(),"a".repeat(64)}));
                d.execSQL(insertReceipt,new Object[]{profile,"M01","correction",meal.factId(),"a".repeat(64)});
                rejected(()->d.execSQL("DELETE FROM core_correction_receipt"));
                rejected(()->d.execSQL("UPDATE core_correction_event SET confirmed_at_utc='changed'"));
                check("2".equals(scalar(d,"SELECT count(*) FROM core_fact")),"Base facts never rewritten");
            }
            try(var current=new Upgrade(c,false)){
                var d=current.getReadableDatabase();
                check("1".equals(scalar(d,"SELECT count(*) FROM core_correction_event"))
                    && "1".equals(scalar(d,"SELECT count(*) FROM core_correction_receipt")),"Separate history and receipt durable");
            }
            out.putString("result","PASS");out.putString("detail","Exact V1 facts and receipt survive rollback of partial DDL and V2 migration; separate correction schema guards/version/link and append-only history");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");
            out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
    }
}
