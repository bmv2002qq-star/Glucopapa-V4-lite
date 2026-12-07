package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.plate.PortionLedger.Unit;

/** Private planning-only store. No transaction or type can write to CORE fact storage. */
final class PrivateMealPlan extends SQLiteOpenHelper {
    static final String DB="private-food-plan.db";
    static final int LIMIT=100;
    private final String profile;
    record Row(String label, Unit unit, BigDecimal quantity) {
        Row {
            if(label==null || label.isBlank() || label.length()>120 ||
                label.codePoints().anyMatch(cp->Character.isISOControl(cp) || Character.getType(cp)==Character.FORMAT) ||
                unit==null || quantity==null || quantity.signum()<=0 || quantity.scale()>3 ||
                quantity.compareTo(new BigDecimal("1000000"))>0)
                throw new IllegalArgumentException("Invalid intended portion");
            label=label.strip();
        }
    }
    record Snapshot(long revision,List<Row> rows) {
        Snapshot { rows=List.copyOf(rows); }
    }
    PrivateMealPlan(Context c,String owner) {
        super(c.getApplicationContext(),DB,null,1);
        if(owner==null || !owner.matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("Invalid profile");
        profile=owner;
    }
    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE plan_head(profile TEXT PRIMARY KEY, revision INTEGER NOT NULL CHECK(revision BETWEEN 1 AND 9007199254740991)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE intended(profile TEXT NOT NULL, ord INTEGER NOT NULL CHECK(ord BETWEEN 0 AND 99), label TEXT NOT NULL, unit TEXT NOT NULL CHECK(unit IN ('G','ML')), qty TEXT NOT NULL, PRIMARY KEY(profile,ord), FOREIGN KEY(profile) REFERENCES plan_head(profile)) WITHOUT ROWID");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int before,int after) { throw new IllegalStateException("No approved plan schema migration"); }
    private long revision(SQLiteDatabase db) {
        try(var c=db.rawQuery("SELECT revision FROM plan_head WHERE profile=?",new String[]{profile})) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }
    Snapshot load() {
        var db=getWritableDatabase();db.beginTransactionNonExclusive();
        try(var cursor=db.rawQuery("SELECT label,unit,qty FROM intended WHERE profile=? ORDER BY ord",new String[]{profile})) {
            var rows=new ArrayList<Row>();
            while(cursor.moveToNext()) rows.add(new Row(cursor.getString(0),Unit.valueOf(cursor.getString(1)),new BigDecimal(cursor.getString(2))));
            return new Snapshot(revision(db),rows);
        } finally { db.endTransaction(); }
    }
    Snapshot store(long expected,List<Row> rows) {
        var stable=List.copyOf(rows);
        if(stable.size()>LIMIT) throw new IllegalArgumentException("Plan capacity");
        var db=getWritableDatabase();db.beginTransaction();
        try {
            long current=revision(db);
            if(current!=expected || current>=9_007_199_254_740_991L) throw new IllegalStateException("Stale plan");
            var h=new ContentValues();h.put("revision",current+1);
            if(current==0) { h.put("profile",profile);db.insertOrThrow("plan_head",null,h); }
            else if(db.update("plan_head",h,"profile=? AND revision=?",new String[]{profile,Long.toString(current)})!=1)
                throw new IllegalStateException("Stale plan");
            db.delete("intended","profile=?",new String[]{profile});
            int ord=0;
            for(Row item:stable) {
                var a=new ContentValues();a.put("profile",profile);a.put("ord",ord++);a.put("label",item.label());
                a.put("unit",item.unit().name());a.put("qty",item.quantity().toPlainString());
                db.insertOrThrow("intended",null,a);
            }
            db.setTransactionSuccessful();return new Snapshot(current+1,stable);
        } finally { db.endTransaction(); }
    }
}
