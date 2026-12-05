package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;

/** Unexported TEST fixture. It accepts synthetic identifiers only; never reads real xDrip. */
final class CgmFixtureStore extends SQLiteOpenHelper {
    static final String DB="g0_cgm_fixture.db";
    static final long MAX=9007199254740991L;
    record Snapshot(long revision,List<Reading> readings){}
    private final CgmIntake normalizer=new CgmIntake(Duration.ofSeconds(5));
    CgmFixtureStore(Context c){super(c,DB,null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE state(id INTEGER PRIMARY KEY CHECK(id=1),revision INTEGER NOT NULL CHECK(revision>=0))");
        db.execSQL("INSERT INTO state VALUES(1,0)");
        db.execSQL("CREATE TABLE reading(profile TEXT NOT NULL,source TEXT NOT NULL,event TEXT NOT NULL,raw_value TEXT,raw_unit TEXT NOT NULL,measured TEXT NOT NULL,received TEXT NOT NULL,trend TEXT,normalized TEXT,quality TEXT NOT NULL,normalization_version TEXT NOT NULL,revision INTEGER NOT NULL UNIQUE,PRIMARY KEY(profile,source,event),CHECK((quality='VALID' AND normalized IS NOT NULL) OR (quality<>'VALID' AND normalized IS NULL)))");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next){throw new IllegalStateException("No fixture migration");}
    private static boolean fixture(String x){return x!=null&&x.matches("synthetic-[A-Za-z0-9_-]{1,100}");}
    private static void scope(Source s,Raw raw){
        if(s==null||raw==null||!fixture(s.profile())||!fixture(s.id())||!fixture(raw.eventId()))throw new IllegalArgumentException("Synthetic identifiers only");
        if(raw.value()!=null&&raw.value().toString().length()>100)throw new IllegalArgumentException("Raw format limit");
        if(raw.trend()!=null&&raw.trend().length()>64)throw new IllegalArgumentException("Trend limit");
    }
    private static long revision(SQLiteDatabase db){
        try(Cursor c=db.rawQuery("SELECT revision FROM state WHERE id=1",null)){
            if(!c.moveToFirst())throw new IllegalStateException("Missing state");
            return c.getLong(0);
        }
    }
    private static BigDecimal decimal(Cursor c,int column){return c.isNull(column)?null:new BigDecimal(c.getString(column));}
    private static Reading row(Cursor c){
        var key=new Key(c.getString(0),c.getString(1),c.getString(2));
        var raw=new Raw(key.eventId(),decimal(c,3),Unit.valueOf(c.getString(4)),Instant.parse(c.getString(5)),c.getString(7));
        return new Reading(key,raw,Instant.parse(c.getString(6)),decimal(c,8),Quality.valueOf(c.getString(9)),c.getString(10));
    }
    private static Reading find(SQLiteDatabase db,Key k){
        try(Cursor c=db.rawQuery("SELECT profile,source,event,raw_value,raw_unit,measured,received,trend,normalized,quality,normalization_version FROM reading WHERE profile=? AND source=? AND event=?",new String[]{k.profile(),k.sourceId(),k.eventId()})){
            return c.moveToFirst()?row(c):null;
        }
    }
    private static boolean equal(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null&&a.compareTo(b)==0;}
    private static boolean same(Reading a,Reading b){
        return a.key().equals(b.key())&&equal(a.raw().value(),b.raw().value())&&a.raw().unit()==b.raw().unit()&&
            a.raw().measured().equals(b.raw().measured())&&Objects.equals(a.raw().trend(),b.raw().trend())&&
            a.quality()==b.quality()&&equal(a.normalizedMmolL(),b.normalizedMmolL())&&a.normalizationVersion().equals(b.normalizationVersion());
    }
    private static String number(BigDecimal x){return x==null?null:x.toString();}
    List<Decision> accept(Source source,List<Raw> batch,Instant received,boolean injectFailure){
        if(batch==null||batch.isEmpty()||batch.size()>1000)throw new IllegalArgumentException("Batch limit");
        var raws=List.copyOf(batch);
        var results=new ArrayList<Decision>();
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            long rev=revision(db);
            for(Raw raw:raws){
                scope(source,raw);
                Reading next=normalizer.normalize(source,raw,received);
                Reading prior=find(db,next.key());
                if(prior!=null){
                    results.add(new Decision(same(prior,next)?Disposition.DUPLICATE:Disposition.CONFLICT,prior));continue;
                }
                if(rev>=MAX)throw new IllegalStateException("Revision exhausted");
                db.execSQL("INSERT INTO reading VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{
                    next.key().profile(),next.key().sourceId(),next.key().eventId(),number(raw.value()),raw.unit().name(),
                    raw.measured().toString(),received.toString(),raw.trend(),number(next.normalizedMmolL()),next.quality().name(),next.normalizationVersion(),++rev});
                results.add(new Decision(Disposition.INSERTED,next));
                if(injectFailure)throw new IllegalStateException("Injected rollback");
            }
            db.execSQL("UPDATE state SET revision=? WHERE id=1",new Object[]{rev});
            db.setTransactionSuccessful();return List.copyOf(results);
        }finally{db.endTransaction();}
    }
    Snapshot snapshot(String profile){
        if(!fixture(profile))throw new IllegalArgumentException("Fixture profile");
        SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
        try{
            long rev=revision(db);var rows=new ArrayList<Reading>();
            try(Cursor c=db.rawQuery("SELECT profile,source,event,raw_value,raw_unit,measured,received,trend,normalized,quality,normalization_version FROM reading WHERE profile=? ORDER BY revision LIMIT 1001",new String[]{profile})){
                while(c.moveToNext()){
                    if(rows.size()>=1000)throw new IllegalStateException("Snapshot limit; paging required");
                    rows.add(row(c));
                }
            }
            rows.sort(Comparator.comparing((Reading r)->r.raw().measured()).thenComparing(r->r.key().sourceId()).thenComparing(r->r.key().eventId()));
            db.setTransactionSuccessful();return new Snapshot(rev,List.copyOf(rows));
        }finally{db.endTransaction();}
    }
}
