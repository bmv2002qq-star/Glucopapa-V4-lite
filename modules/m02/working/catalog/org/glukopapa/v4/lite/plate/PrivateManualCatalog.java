package org.glukopapa.v4.lite.plate;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import static org.glukopapa.v4.lite.plate.ManualCatalog.*;

/** Display-only, user-entered catalog in the installing app's private data directory.
 * A version is immutable and a projection change is one transaction. No prepopulation. */
public final class PrivateManualCatalog extends SQLiteOpenHelper {
    public static final String DATABASE="working-food-catalog.db";
    private final String profile;
    public PrivateManualCatalog(Context context,String profile) {
        super(context.getApplicationContext(),DATABASE,null,1);
        this.profile=id(profile);
    }
    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE product_version(profile TEXT NOT NULL, id TEXT NOT NULL, rev INTEGER NOT NULL CHECK(rev BETWEEN 1 AND 9007199254740991), name TEXT NOT NULL, source TEXT NOT NULL, basis TEXT NOT NULL CHECK(basis IN ('G','ML')), carbs TEXT, protein TEXT, fat TEXT, kcal TEXT, PRIMARY KEY(profile,id,rev)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE product_head(profile TEXT NOT NULL, id TEXT NOT NULL, rev INTEGER NOT NULL, hidden INTEGER NOT NULL CHECK(hidden IN (0,1)), PRIMARY KEY(profile,id), FOREIGN KEY(profile,id,rev) REFERENCES product_version(profile,id,rev)) WITHOUT ROWID");
        db.execSQL("CREATE TRIGGER immutable_product_update BEFORE UPDATE ON product_version BEGIN SELECT RAISE(ABORT,'immutable product'); END");
        db.execSQL("CREATE TRIGGER immutable_product_delete BEFORE DELETE ON product_version BEGIN SELECT RAISE(ABORT,'immutable product'); END");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {
        throw new IllegalStateException("No approved catalog migration");
    }

    public Version create(String product,ManualEntry input) {
        var v=materializeVersion(profile,id(product),1,input);
        var db=getWritableDatabase();db.beginTransaction();
        try {
            if(head(db,product)!=null) throw new IllegalStateException("Product exists");
            try(var c=db.rawQuery("SELECT COUNT(*) FROM product_head WHERE profile=?",new String[]{profile})) {
                if(!c.moveToFirst() || c.getLong(0)>=2000) throw new IllegalStateException("Catalog limit");
            }
            put(db,v);
            var projection=new ContentValues();
            projection.put("profile",profile);projection.put("id",product);projection.put("rev",1);projection.put("hidden",0);
            db.insertOrThrow("product_head",null,projection);
            db.setTransactionSuccessful();
            return v;
        } finally { db.endTransaction(); }
    }
    public Version edit(String product,long expected,ManualEntry input) {
        id(product);
        var db=getWritableDatabase();db.beginTransaction();
        try {
            var h=required(db,product,expected);
            if(h.hidden()) throw new IllegalStateException("Hidden product");
            var v=materializeVersion(profile,product,Math.addExact(expected,1),input);
            put(db,v);
            var change=new ContentValues();change.put("rev",v.revision());
            apply(db,product,expected,change);
            db.setTransactionSuccessful();
            return v;
        } finally { db.endTransaction(); }
    }
    public void setHidden(String product,long expected,boolean hidden) {
        id(product);
        var db=getWritableDatabase();db.beginTransaction();
        try {
            required(db,product,expected);
            var change=new ContentValues();change.put("hidden",hidden?1:0);
            apply(db,product,expected,change);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    public Optional<Version> exact(String product,long revision) {
        id(product);
        if(revision<1 || revision>9007199254740991L) throw new IllegalArgumentException("Version");
        try(var c=getReadableDatabase().rawQuery("SELECT id,rev,name,source,basis,carbs,protein,fat,kcal FROM product_version WHERE profile=? AND id=? AND rev=?",
                new String[]{profile,product,Long.toString(revision)})) {
            return c.moveToFirst()?Optional.of(parse(c)):Optional.empty();
        }
    }
    /** Run a narrow synchronous operation on the exact current visible version.
     *  Writer reservation prevents a competing catalogue change until the operation returns.
     *  The callback must not write this catalogue or acquire a lock in reverse catalogue order. */
    public <T> Optional<T> whileCurrentVisible(String product,long revision,java.util.function.Function<Version,T> operation) {
        id(product);
        if(revision<1 || revision>9007199254740991L)throw new IllegalArgumentException("Version");
        java.util.Objects.requireNonNull(operation);
        var db=getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            var head=head(db,product);
            if(head==null||head.hidden()||head.revision()!=revision)return Optional.empty();
            Version found;
            try(var c=db.rawQuery("SELECT id,rev,name,source,basis,carbs,protein,fat,kcal FROM product_version WHERE profile=? AND id=? AND rev=?",
                    new String[]{profile,product,Long.toString(revision)})){
                if(!c.moveToFirst())return Optional.empty();
                found=parse(c);
            }
            var result=java.util.Objects.requireNonNull(operation.apply(found));
            db.setTransactionSuccessful();
            return Optional.of(result);
        }finally{db.endTransaction();}
    }
    public List<Version> visible() { return byVisibility(false); }
    public List<Version> hidden() { return byVisibility(true); }
    public void changeVisibility(String product,long expectedRevision,boolean toHidden) {
        id(product);
        var db=getWritableDatabase();db.beginTransaction();
        try {
            var current=required(db,product,expectedRevision);
            if(current.hidden()==toHidden)throw new IllegalStateException("Stale visibility");
            var values=new ContentValues();values.put("hidden",toHidden?1:0);
            apply(db,product,expectedRevision,values);
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private List<Version> byVisibility(boolean hidden) {
        try(var c=getReadableDatabase().rawQuery("SELECT v.id,v.rev,v.name,v.source,v.basis,v.carbs,v.protein,v.fat,v.kcal FROM product_head h JOIN product_version v ON v.profile=h.profile AND v.id=h.id AND v.rev=h.rev WHERE h.profile=? AND h.hidden=? ORDER BY v.name,v.id LIMIT 2001",new String[]{profile,hidden?"1":"0"})) {
            var items=new ArrayList<Version>();
            while(c.moveToNext()) items.add(parse(c));
            if(items.size()>2000) throw new IllegalStateException("Catalog limit");
            return List.copyOf(items);
        }
    }
    private record Head(long revision,boolean hidden) {}
    private Head head(SQLiteDatabase db,String product) {
        try(var c=db.rawQuery("SELECT rev,hidden FROM product_head WHERE profile=? AND id=?",new String[]{profile,product})) {
            return c.moveToFirst()?new Head(c.getLong(0),c.getInt(1)!=0):null;
        }
    }
    private Head required(SQLiteDatabase db,String product,long expected) {
        var h=head(db,product);
        if(h==null || expected!=h.revision()) throw new IllegalStateException("Stale catalog version");
        return h;
    }
    private void apply(SQLiteDatabase db,String product,long expected,ContentValues updates) {
        if(db.update("product_head",updates,"profile=? AND id=? AND rev=?",new String[]{profile,product,Long.toString(expected)})!=1)
            throw new IllegalStateException("Stale catalog version");
    }
    private void put(SQLiteDatabase db,Version v) {
        var columns=new ContentValues();
        columns.put("profile",profile);columns.put("id",v.id());columns.put("rev",v.revision());
        columns.put("name",v.displayName());columns.put("source",v.declaredSource());columns.put("basis",v.product().basis().name());
        var n=v.product().per100();
        number(columns,"carbs",n.carbsG());number(columns,"protein",n.proteinG());
        number(columns,"fat",n.fatG());number(columns,"kcal",n.kcal());
        db.insertOrThrow("product_version",null,columns);
    }
    private Version parse(Cursor c) {
        return materializeVersion(profile,c.getString(0),c.getLong(1),new ManualEntry(c.getString(2),c.getString(3),
            PortionLedger.Unit.valueOf(c.getString(4)),c.getString(5),c.getString(6),c.getString(7),c.getString(8)));
    }
    private static void number(ContentValues c,String key,java.math.BigDecimal n) {
        if(n==null)c.putNull(key);else c.put(key,n.toPlainString());
    }
    private static String id(String text) {
        if(text==null || !text.matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("Identifier");
        return text;
    }
}
