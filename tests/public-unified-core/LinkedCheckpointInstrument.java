package org.glukopapa.v4.lite.checkpoint;
import android.app.Activity;
import android.app.Instrumentation;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.os.Bundle;
import java.time.Instant;
import java.time.ZoneId;

public final class LinkedCheckpointInstrument extends Instrumentation {
    private static final String ID="17000000-0000-4000-8000-000000000001";
    private Bundle args;
    @Override public void onCreate(Bundle a){super.onCreate(a);args=a;start();}
    private static void need(boolean ok){if(!ok)throw new IllegalStateException("Synthetic checkpoint invariant");}
    @Override public void onStart(){
        var result=new Bundle();
        try{
            var ctx=getTargetContext();
            need(Build.VERSION.SDK_INT==36 && "ranchu".equals(Build.HARDWARE)
                && "org.glukopapa.v4.lite.core".equals(ctx.getPackageName()));
            var phase=args.getString("phase","");
            var meal=args.getString("meal","");
            need(meal.matches("[a-f0-9-]{36}"));
            var prefs=ctx.getSharedPreferences("private-local-injection-attempt",0);
            try(var db=SQLiteDatabase.openDatabase(ctx.getDatabasePath("v4-working-ledger.db").getPath(),null,SQLiteDatabase.OPEN_READONLY);
                var p=db.rawQuery("SELECT epoch, revision FROM core_profile",null);
                var rows=db.rawQuery("SELECT fact_id, kind, revision FROM core_fact ORDER BY revision",null)){
                need(p.moveToFirst() && p.getLong(1)==2 && p.getCount()==1);
                long epoch=p.getLong(0);
                need(rows.getCount()==2 && rows.moveToFirst() && meal.equals(rows.getString(0))
                    && "MEAL".equals(rows.getString(1)) && rows.getLong(2)==1
                    && rows.moveToNext() && "MEAL".equals(rows.getString(1)) && rows.getLong(2)==2);
                if("seed".equals(phase)){
                    need(prefs.getAll().isEmpty());
                    var now=Instant.now();
                    need(prefs.edit().putString("id",ID).putLong("epoch",epoch)
                        .putString("medication","SyntheticCheckpointOnly").putString("units","1")
                        .putString("class","RAPID").putString("at",now.minusSeconds(90).toString())
                        .putString("confirmed",now.toString()).putString("zone",ZoneId.systemDefault().getId())
                        .putString("meal-id",meal).putLong("meal-epoch",epoch).putLong("meal-revision",1)
                        .putLong("meal-sequence",0).commit());
                } else {
                    need("verify".equals(phase) && ID.equals(prefs.getString("id",""))
                        && meal.equals(prefs.getString("meal-id","")) && prefs.getLong("meal-revision",0)==1);
                }
            }
            result.putString("checkpoint","PASS");
            finish(Activity.RESULT_OK,result);
        }catch(RuntimeException failure){
            result.putString("checkpoint","FAIL:"+failure.getClass().getSimpleName());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
