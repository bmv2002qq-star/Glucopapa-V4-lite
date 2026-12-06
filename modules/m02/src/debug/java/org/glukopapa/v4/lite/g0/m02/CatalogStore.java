package org.glukopapa.v4.lite.g0.m02;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import java.math.BigDecimal;
import java.util.*;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.PortionLedger;

/** Debug-only local synthetic catalog. No bundled nutrient database or CORE history.
 * Independent from CORE restore; no external IPC or use in a committed meal yet.
 */
final class CatalogStore extends SQLiteOpenHelper {
    static final String DB="g0_catalog.db";
    static final String PROFILE="synthetic-p1";
    static final long MAX=9007199254740991L;
    record Entry(String id,long version,String label,String source,PortionLedger.Unit unit,PortionLedger.Nutrients per100){}
    record Head(Entry entry,boolean hidden,long generation){}
    CatalogStore(Context c){super(c,DB,null,1);}
    @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE versions(id TEXT NOT NULL,version INTEGER NOT NULL CHECK(version>=1),label TEXT NOT NULL,source TEXT NOT NULL,unit TEXT NOT NULL CHECK(unit IN('G','ML')),carbs TEXT,protein TEXT,fat TEXT,kcal TEXT,PRIMARY KEY(id,version))");
        db.execSQL("CREATE TABLE heads(id TEXT PRIMARY KEY NOT NULL,version INTEGER NOT NULL,hidden INTEGER NOT NULL CHECK(hidden IN(0,1)),generation INTEGER NOT NULL CHECK(generation>=1),FOREIGN KEY(id,version) REFERENCES versions(id,version))");
        db.execSQL("CREATE TRIGGER versions_immutable_update BEFORE UPDATE ON versions BEGIN SELECT RAISE(ABORT,'immutable catalog version'); END");
        db.execSQL("CREATE TRIGGER versions_immutable_delete BEFORE DELETE ON versions BEGIN SELECT RAISE(ABORT,'immutable catalog version'); END");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next){throw new IllegalStateException("Unsupported catalog migration");}
    static void id(String id){if(id==null||!id.matches("synthetic-[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException("Synthetic product ID");}
    static String decimal(BigDecimal v){return v==null?null:v.stripTrailingZeros().toPlainString();}
    static BigDecimal number(Cursor c,int i){return c.isNull(i)?null:new BigDecimal(c.getString(i));}
    private static Entry validate(String id,long version,ManualCatalog.ManualEntry draft){
        id(id);if(version<1||version>MAX)throw new IllegalArgumentException("Catalog version");
        // Reuse existing validated manual-entry parsing; no unverified built-in defaults.
        var validated=new ManualCatalog(PROFILE).create(id,draft);
        return new Entry(id,version,validated.displayName(),validated.declaredSource(),validated.product().basis(),validated.product().per100());
    }
    static Entry exact(SQLiteDatabase db,String id,long version){
        id(id);
        try(var c=db.rawQuery("SELECT label,source,unit,carbs,protein,fat,kcal FROM versions WHERE id=? AND version=?",new String[]{id,Long.toString(version)})){
            if(!c.moveToFirst())return null;
            var draft=new ManualCatalog.ManualEntry(c.getString(0),c.getString(1),PortionLedger.Unit.valueOf(c.getString(2)),
                decimal(number(c,3)),decimal(number(c,4)),decimal(number(c,5)),decimal(number(c,6)));
            return validate(id,version,draft);
        }
    }
    Entry exact(String id,long version){return exact(getReadableDatabase(),id,version);}
    private static Head head(SQLiteDatabase db,String id){
        id(id);
        try(var c=db.rawQuery("SELECT version,hidden,generation FROM heads WHERE id=?",new String[]{id})){
            if(!c.moveToFirst())return null;
            var entry=exact(db,id,c.getLong(0));
            if(entry==null||c.getLong(2)<entry.version())throw new IllegalStateException("Catalog head corruption");
            return new Head(entry,c.getInt(1)!=0,c.getLong(2));
        }
    }
    Head head(String id){
        var db=getReadableDatabase();db.beginTransaction();
        try{var result=head(db,id);db.setTransactionSuccessful();return result;}finally{db.endTransaction();}
    }
    private static void insert(SQLiteDatabase db,Entry e){
        var n=e.per100();
        db.execSQL("INSERT INTO versions VALUES(?,?,?,?,?,?,?,?,?)",new Object[]{e.id(),e.version(),e.label(),e.source(),e.unit().name(),
            decimal(n.carbsG()),decimal(n.proteinG()),decimal(n.fatG()),decimal(n.kcal())});
    }
    Head create(String id,ManualCatalog.ManualEntry draft){
        var e=validate(id,1,draft);var db=getWritableDatabase();db.beginTransaction();
        try{
            if(head(db,id)!=null)throw new IllegalStateException("Product exists");
            insert(db,e);db.execSQL("INSERT INTO heads VALUES(?,1,0,1)",new Object[]{id});
            var result=head(db,id);db.setTransactionSuccessful();return result;
        }finally{db.endTransaction();}
    }
    Head edit(String id,long expectedGeneration,ManualCatalog.ManualEntry draft,boolean fault){
        var db=getWritableDatabase();db.beginTransaction();
        try{
            var old=require(db,id,expectedGeneration);
            if(old.hidden()||old.entry().version()>=MAX)throw new IllegalStateException("Product unavailable");
            var e=validate(id,old.entry().version()+1,draft);insert(db,e);
            if(fault)throw new IllegalStateException("Injected catalog rollback");
            db.execSQL("UPDATE heads SET version=?,generation=? WHERE id=?",new Object[]{e.version(),old.generation()+1,id});
            var result=head(db,id);db.setTransactionSuccessful();return result;
        }finally{db.endTransaction();}
    }
    private static Head require(SQLiteDatabase db,String id,long generation){
        var h=head(db,id);
        if(h==null||h.generation()!=generation||generation>=MAX)throw new IllegalStateException("Stale catalog generation");
        return h;
    }
    Head visibility(String id,long expectedGeneration,boolean hidden){
        var db=getWritableDatabase();db.beginTransaction();
        try{
            var old=require(db,id,expectedGeneration);
            if(old.hidden()!=hidden)db.execSQL("UPDATE heads SET hidden=?,generation=? WHERE id=?",new Object[]{hidden?1:0,old.generation()+1,id});
            var result=head(db,id);db.setTransactionSuccessful();return result;
        }finally{db.endTransaction();}
    }
    List<Head> visible(){
        var db=getReadableDatabase();db.beginTransaction();
        try(var c=db.rawQuery("SELECT id FROM heads WHERE hidden=0 ORDER BY id LIMIT 501",null)){
            var out=new ArrayList<Head>();while(c.moveToNext()){
                if(out.size()>=500)throw new IllegalStateException("Catalog list limit");
                out.add(head(db,c.getString(0)));
            }
            out.sort(Comparator.comparing((Head h)->h.entry().label()).thenComparing(h->h.entry().id()));
            db.setTransactionSuccessful();return List.copyOf(out);
        }finally{db.endTransaction();}
    }
}
