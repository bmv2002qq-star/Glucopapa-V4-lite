package org.glukopapa.v4.lite.g0.core;
import android.database.sqlite.SQLiteDatabase;
import java.util.List;
/** Non-authorizing, append-only identities retained across private TEST restore. */
final class RestoreRequestGuard {
    static void create(SQLiteDatabase db){
        db.execSQL("CREATE TABLE restore_request_guard(profile TEXT NOT NULL CHECK(profile IN('synthetic-p1','synthetic-p2')),actor TEXT NOT NULL CHECK(actor IN('M01','M02','M03')),request_id TEXT NOT NULL CHECK(length(request_id) BETWEEN 11 AND 110 AND substr(request_id,1,10)='synthetic-'),PRIMARY KEY(profile,actor,request_id))");
        db.execSQL("CREATE TRIGGER restore_guard_no_delete BEFORE DELETE ON restore_request_guard BEGIN SELECT RAISE(ABORT,'Immutable restore guard'); END");
        db.execSQL("CREATE TRIGGER restore_guard_no_update BEFORE UPDATE ON restore_request_guard BEGIN SELECT RAISE(ABORT,'Immutable restore guard'); END");
    }
    static boolean contains(SQLiteDatabase db,String profile,String actor,String id){
        try(var c=db.rawQuery("SELECT 1 FROM restore_request_guard WHERE profile=? AND actor=? AND request_id=?",new String[]{profile,actor,id})){return c.moveToFirst();}
    }
    private static void put(SQLiteDatabase dst,String p,String a,String id){
        if(!("synthetic-p1".equals(p)||"synthetic-p2".equals(p))||!List.of("M01","M02","M03").contains(a)||id==null||!id.matches("synthetic-[A-Za-z0-9_-]{1,100}"))
            throw new IllegalStateException("Invalid restored request identity");
        // Use conflict clause specific to the primary key. Do not silently ignore invalid constraints.
        dst.execSQL("INSERT INTO restore_request_guard VALUES(?,?,?) ON CONFLICT(profile,actor,request_id) DO NOTHING",new Object[]{p,a,id});
    }
    static void remember(SQLiteDatabase dst,SQLiteDatabase src){
        // dst==src: existing guard rows are already retained and immutable. Avoid iterating over writes to the same table.
        var queries=new java.util.ArrayList<String>(List.of("SELECT profile,owner,request_id FROM receipt","SELECT profile,actor,request_id FROM correction_receipt"));
        if(dst!=src)queries.add("SELECT profile,actor,request_id FROM restore_request_guard");
        for(String query:queries)try(var c=src.rawQuery(query,null)){
            int count=0;
            while(c.moveToNext()){
                if(++count>10000)throw new IllegalStateException("Restore identity limit");
                put(dst,c.getString(0),c.getString(1),c.getString(2));
            }
        }
    }
}
