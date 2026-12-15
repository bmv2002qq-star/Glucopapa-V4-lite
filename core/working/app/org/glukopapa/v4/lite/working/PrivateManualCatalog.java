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
        super(context.getApplicationContext(),DATABASE,null,3);
        this.profile=id(profile);
    }
    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE product_version(profile TEXT NOT NULL, id TEXT NOT NULL, rev INTEGER NOT NULL CHECK(rev BETWEEN 1 AND 9007199254740991), name TEXT NOT NULL, source TEXT NOT NULL, basis TEXT NOT NULL CHECK(basis IN ('G','ML')), carbs TEXT, protein TEXT, fat TEXT, kcal TEXT, PRIMARY KEY(profile,id,rev)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE product_head(profile TEXT NOT NULL, id TEXT NOT NULL, rev INTEGER NOT NULL, hidden INTEGER NOT NULL CHECK(hidden IN (0,1)), PRIMARY KEY(profile,id), FOREIGN KEY(profile,id,rev) REFERENCES product_version(profile,id,rev)) WITHOUT ROWID");
        createFavoriteTable(db);createPantryTable(db);
        db.execSQL("CREATE TRIGGER immutable_product_update BEFORE UPDATE ON product_version BEGIN SELECT RAISE(ABORT,'immutable product'); END");
        db.execSQL("CREATE TRIGGER immutable_product_delete BEFORE DELETE ON product_version BEGIN SELECT RAISE(ABORT,'immutable product'); END");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {
        if(newVersion==3 && (oldVersion==1 || oldVersion==2)) { if(oldVersion==1)createFavoriteTable(db);createPantryTable(db);return; }
        throw new IllegalStateException("No approved catalog migration");
    }


    private static void createFavoriteTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE product_favorite(profile TEXT NOT NULL,id TEXT NOT NULL,PRIMARY KEY(profile,id),FOREIGN KEY(profile,id) REFERENCES product_head(profile,id) ON DELETE CASCADE) WITHOUT ROWID");
    }
    private static void createPantryTable(SQLiteDatabase db){
        db.execSQL("CREATE TABLE product_pantry(profile TEXT NOT NULL,id TEXT NOT NULL,PRIMARY KEY(profile,id),FOREIGN KEY(profile,id) REFERENCES product_head(profile,id) ON DELETE CASCADE) WITHOUT ROWID");
    }
    public record PantrySnapshot(List<Version> visible,java.util.Set<String> selected,long visibleSelected){}
    public PantrySnapshot pantrySnapshot(){
        var db=getReadableDatabase();db.beginTransactionNonExclusive();
        try{
            var visible=visible();
            var selected=new java.util.HashSet<String>();
            try(var c=db.rawQuery("SELECT id FROM product_pantry WHERE profile=? ORDER BY id LIMIT 21",new String[]{profile})){
                while(c.moveToNext())selected.add(c.getString(0));
            }
            if(selected.size()>20)throw new IllegalStateException("Pantry limit");
            long visibleSelected=visible.stream().filter(v->selected.contains(v.id())).count();
            db.setTransactionSuccessful();return new PantrySnapshot(visible,java.util.Set.copyOf(selected),visibleSelected);
        }finally{db.endTransaction();}
    }
    public void removeHiddenPantry(){
        getWritableDatabase().delete("product_pantry",
            "profile=? AND id IN (SELECT id FROM product_head WHERE profile=? AND hidden=1)",new String[]{profile,profile});
    }
    public boolean setPantry(String product,long expectedRevision,boolean checked){
        id(product);var db=getWritableDatabase();db.beginTransaction();
        try{
            if(required(db,product,expectedRevision).hidden())throw new IllegalStateException("Hidden product");
            if(checked){
                boolean already;
                try(var c=db.rawQuery("SELECT 1 FROM product_pantry WHERE profile=? AND id=?",new String[]{profile,product})){
                    already=c.moveToFirst();
                }
                if(!already){
                    try(var c=db.rawQuery("SELECT COUNT(*) FROM product_pantry WHERE profile=?",new String[]{profile})){
                        if(!c.moveToFirst()||c.getInt(0)>=20)return false;
                    }
                    var values=new android.content.ContentValues();values.put("profile",profile);values.put("id",product);
                    db.insertOrThrow("product_pantry",null,values);
                }
            }else db.delete("product_pantry","profile=? AND id=?",new String[]{profile,product});
            db.setTransactionSuccessful();return true;
        }finally{db.endTransaction();}
    }
    public record CatalogCard(Version version,boolean favorite) {}
    public List<CatalogCard> visibleCards(boolean onlyFavorites) {
        var rows=new ArrayList<CatalogCard>();
        String sql="SELECT v.id,v.rev,v.name,v.source,v.basis,v.carbs,v.protein,v.fat,v.kcal,f.id FROM product_head h JOIN product_version v ON v.profile=h.profile AND v.id=h.id AND v.rev=h.rev LEFT JOIN product_favorite f ON f.profile=h.profile AND f.id=h.id WHERE h.profile=? AND h.hidden=0";
        if(onlyFavorites)sql+=" AND f.id IS NOT NULL";
        try(var c=getReadableDatabase().rawQuery(sql+" ORDER BY v.name,v.id LIMIT 2001",new String[]{profile})){
            while(c.moveToNext())rows.add(new CatalogCard(parse(c),!c.isNull(9)));
            if(rows.size()>2000)throw new IllegalStateException("Catalog limit");
        }
        return List.copyOf(rows);
    }
    public void setFavorite(String product,long expectedRevision,boolean favorite) {
        id(product);
        var db=getWritableDatabase();db.beginTransaction();
        try{
            if(required(db,product,expectedRevision).hidden())throw new IllegalStateException("Hidden product");
            if(favorite)db.execSQL("INSERT INTO product_favorite(profile,id) VALUES(?,?) ON CONFLICT(profile,id) DO NOTHING",new Object[]{profile,product});
            else db.delete("product_favorite","profile=? AND id=?",new String[]{profile,product});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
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
    /** Reserve the catalog writer until a narrow, synchronous plan commit completes.
     * Caller may open the plan DB in commit, never in reverse order. No catalog write. */
    public <T> T commitWhileVisible(String product,long revision,java.util.function.Supplier<T> commit) {
        id(product);
        var db=getWritableDatabase();
        db.beginTransactionNonExclusive();
        try {
            var current=head(db,product);
            if(current==null || current.hidden() || current.revision()!=revision)return null;
            var result=commit.get();
            db.setTransactionSuccessful();
            return result;
        } finally { db.endTransaction(); }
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

    public CatalogTransfer.Snapshot exportSnapshot() {
        var db=getReadableDatabase();
        db.beginTransactionNonExclusive();
        try {
            var rows=new ArrayList<CatalogTransfer.Row>();
            var heads=new ArrayList<CatalogTransfer.Head>();
            try(var c=db.rawQuery("SELECT id,rev,name,source,basis,carbs,protein,fat,kcal FROM product_version WHERE profile=? ORDER BY id,rev LIMIT ?",
                                  new String[]{profile,Integer.toString(CatalogTransfer.MAX_VERSIONS+1)})) {
                while(c.moveToNext()) {
                    if(rows.size()==CatalogTransfer.MAX_VERSIONS)throw new IllegalStateException("Too many catalog versions for transfer; nothing exported");
                    rows.add(new CatalogTransfer.Row(c.getString(0),c.getLong(1),new ManualEntry(
                        c.getString(2),c.getString(3),PortionLedger.Unit.valueOf(c.getString(4)),
                        c.getString(5),c.getString(6),c.getString(7),c.getString(8))));
                }
            }
            try(var c=db.rawQuery("SELECT id,rev,hidden FROM product_head WHERE profile=? ORDER BY id LIMIT ?",
                                  new String[]{profile,Integer.toString(CatalogTransfer.MAX_HEADS+1)})) {
                while(c.moveToNext()) {
                    if(heads.size()==CatalogTransfer.MAX_HEADS)throw new IllegalStateException("Too many products for transfer; nothing exported");
                    heads.add(new CatalogTransfer.Head(c.getString(0),c.getLong(1),c.getInt(2)==1));
                }
            }
            var snapshot=new CatalogTransfer.Snapshot(rows,heads);
            db.setTransactionSuccessful();return snapshot;
        } finally { db.endTransaction(); }
    }

    public void importIntoEmpty(CatalogTransfer.Snapshot in) {
        java.util.Objects.requireNonNull(in);
        if(in.rows().isEmpty())throw new IllegalArgumentException("Catalog archive has no products");
        var db=getWritableDatabase();
        db.beginTransaction();
        try {
            try(var c=db.rawQuery("SELECT (EXISTS(SELECT 1 FROM product_version WHERE profile=?)) OR "+
                                  "(EXISTS(SELECT 1 FROM product_head WHERE profile=?))",new String[]{profile,profile})) {
                if(!c.moveToFirst()||c.getInt(0)!=0)throw new IllegalStateException("Target catalog is not empty; nothing replaced");
            }
            for(var r:in.rows())put(db,materializeVersion(profile,r.id(),r.revision(),r.entry()));
            for(var h:in.heads()){
                var n=new ContentValues();n.put("profile",profile);n.put("id",h.id());
                n.put("rev",h.revision());n.put("hidden",h.hidden()?1:0);
                db.insertOrThrow("product_head",null,n);
            }
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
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
