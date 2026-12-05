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
                case "seedCgm":
                    try(var store=new TypedFixtureStore(c)){
                        var u=new UnifiedFixture(store);
                        var t=java.time.Instant.parse("2026-01-01T00:00:00Z");
                        var a=new org.glukopapa.v4.lite.cgm.CgmIntake.Source("synthetic-p1","synthetic-a",true);
                        var b=new org.glukopapa.v4.lite.cgm.CgmIntake.Source("synthetic-p1","synthetic-b",false);
                        var one=new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-event",new java.math.BigDecimal("180"),org.glukopapa.v4.lite.cgm.CgmIntake.Unit.MG_DL,t,null);
                        var unknown=new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-missing",null,org.glukopapa.v4.lite.cgm.CgmIntake.Unit.MG_DL,t,null);
                        u.append(a,0,java.util.List.of(one,unknown),t,false);
                        u.append(b,0,java.util.List.of(one),t,false);
                        if(u.snapshot("synthetic-p1",0).revision()!=5)throw new IllegalStateException("CGM revision");
                    }
                    return "3 CGM rows";
                case "verify":
                    try(var store=new TypedFixtureStore(c)){
                        var db=store.getReadableDatabase();
                        try(Cursor q=db.rawQuery("SELECT (SELECT count(*) FROM fact),(SELECT count(*) FROM meal_line),(SELECT count(*) FROM injection),(SELECT count(*) FROM receipt),(SELECT revision FROM state)",null)){
                            if(!q.moveToFirst()||q.getInt(0)!=2||q.getInt(1)!=2||q.getInt(2)!=1||q.getInt(3)!=2||q.getInt(4)!=5)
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
