package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.Cursor;

final class TypedIpcAdmin {
    static String run(Context c,String mode){
        var prefs=c.getSharedPreferences(TypedFixtureProvider.PREFS,0);
        synchronized(RegistryState.class){
            switch(mode){
                case "seed":
                    if(!prefs.edit().clear().commit())throw new IllegalStateException("Gate reset");
                    c.deleteDatabase(TypedFixtureStore.DB);
                    try(var store=new TypedFixtureStore(c)){store.getWritableDatabase();}
                    if(!prefs.edit().putBoolean("M01",true).putBoolean("M02",true).putBoolean("M03",true).commit())throw new IllegalStateException("Gate init");
                    return "seeded";
                case "disable":
                case "enable":
                    if(!prefs.edit().putBoolean("M02",mode.equals("enable")).commit())throw new IllegalStateException("Gate update");
                    return mode;
                case "verify":
                    try(var store=new TypedFixtureStore(c)){
                        var db=store.getReadableDatabase();
                        try(Cursor q=db.rawQuery("SELECT (SELECT count(*) FROM fact),(SELECT count(*) FROM meal_line),(SELECT count(*) FROM injection),(SELECT count(*) FROM receipt),(SELECT revision FROM state)",null)){
                            if(!q.moveToFirst()||q.getInt(0)!=2||q.getInt(1)!=2||q.getInt(2)!=1||q.getInt(3)!=2||q.getInt(4)!=2)
                                throw new IllegalStateException("Unexpected fact counts");
                        }
                        try(Cursor q=db.rawQuery("SELECT count(*) FROM injection i JOIN meal m ON i.profile=m.profile AND i.meal_id=m.id",null)){
                            if(!q.moveToFirst()||q.getInt(0)!=1)throw new IllegalStateException("Missing explicit link");
                        }
                    }
                    return "2 facts; 2 receipts; linked";
                case "cleanup":
                    if(!prefs.edit().clear().commit())throw new IllegalStateException("Gate cleanup");
                    c.deleteDatabase(TypedFixtureStore.DB);
                    if(c.getDatabasePath(TypedFixtureStore.DB).exists())throw new IllegalStateException("Fixture remains");
                    return "clean";
                default:throw new IllegalArgumentException("Unknown mode");
            }
        }
    }
}
