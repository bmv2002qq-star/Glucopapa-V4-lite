package org.glukopapa.v4.lite.g0.core;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;
import org.glukopapa.v4.lite.contract.FactCodec;

/** One debug-only SQLite snapshot/commit boundary for synthetic CGM and recorded facts. */
final class UnifiedFixture {
    private static final long MAX=9007199254740991L;
    private static final String COLS="profile,source,event,raw_value,raw_unit,measured,received,trend,normalized,quality,normalization_version";
    private final TypedFixtureStore store;
    private final CgmIntake intake=new CgmIntake(Duration.ofSeconds(5));
    UnifiedFixture(TypedFixtureStore store){this.store=Objects.requireNonNull(store);}
    static void createCgmTable(SQLiteDatabase db){
        db.execSQL("CREATE TABLE cgm_reading(profile TEXT NOT NULL,source TEXT NOT NULL,event TEXT NOT NULL,raw_value TEXT,raw_unit TEXT NOT NULL,measured TEXT NOT NULL,received TEXT NOT NULL,trend TEXT,normalized TEXT,quality TEXT NOT NULL,normalization_version TEXT NOT NULL,epoch INTEGER NOT NULL,revision INTEGER NOT NULL UNIQUE,PRIMARY KEY(profile,source,event,epoch),CHECK((quality='VALID' AND normalized IS NOT NULL) OR (quality<>'VALID' AND normalized IS NULL)))");
    }
    record CgmEntry(long revision,Reading reading){}
    record FactEntry(String id,String owner,String kind,long version,long revision,Instant occurred,Instant confirmed,
                     FactCodec.Meal meal,FactCodec.Injection injection){}
    record Snapshot(String profile,long revision,long epoch,List<FactEntry> facts,List<CgmEntry> cgm,boolean realHistoryProven){}
    private static String number(BigDecimal n){return n==null?null:n.toString();}
    private static BigDecimal decimal(Cursor c,int i){return c.isNull(i)?null:new BigDecimal(c.getString(i));}
    private static boolean profile(String p){return "synthetic-p1".equals(p)||"synthetic-p2".equals(p);}
    static final class EpochChanged extends IllegalStateException{EpochChanged(){super("Fixture epoch changed");}}
    List<Decision> append(Source source,long expectedEpoch,List<Raw> batch,Instant received,boolean fault){
        if(source==null||!profile(source.profile())||batch==null||batch.isEmpty()||batch.size()>1000)
            throw new IllegalArgumentException("Fixture scope or batch");
        List<Raw> input=List.copyOf(batch);
        var db=store.getWritableDatabase();db.beginTransaction();
        try{
            long[] stamp=TypedFixtureStore.state(db);long rev=stamp[0];
            if(stamp[1]!=expectedEpoch)throw new EpochChanged();
            var decisions=new ArrayList<Decision>();
            for(Raw raw:input){
                CgmFixtureStore.scope(source,raw);
                Reading r=intake.normalize(source,raw,received),prior=null;
                try(Cursor c=db.rawQuery("SELECT "+COLS+" FROM cgm_reading WHERE profile=? AND source=? AND event=? AND epoch=?",
                    new String[]{source.profile(),source.id(),raw.eventId(),Long.toString(expectedEpoch)})){
                    if(c.moveToFirst())prior=CgmFixtureStore.row(c);
                }
                if(prior!=null){decisions.add(new Decision(CgmFixtureStore.same(prior,r)?Disposition.DUPLICATE:Disposition.CONFLICT,prior));continue;}
                if(rev>=MAX)throw new IllegalStateException("Revision exhausted");
                db.execSQL("INSERT INTO cgm_reading VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{
                    source.profile(),source.id(),raw.eventId(),number(raw.value()),raw.unit().name(),raw.measured().toString(),
                    received.toString(),raw.trend(),number(r.normalizedMmolL()),r.quality().name(),r.normalizationVersion(),expectedEpoch,++rev});
                decisions.add(new Decision(Disposition.INSERTED,r));
                if(fault)throw new IllegalStateException("Injected unified rollback");
            }
            db.execSQL("UPDATE state SET revision=? WHERE id=1",new Object[]{rev});
            db.setTransactionSuccessful();return List.copyOf(decisions);
        }finally{db.endTransaction();}
    }
    private static FactCodec.Meal meal(SQLiteDatabase db,String p,String id){
        String plan;
        try(Cursor c=db.rawQuery("SELECT plan_id FROM meal WHERE profile=? AND id=?",new String[]{p,id})){
            if(!c.moveToFirst())throw new IllegalStateException("Missing meal");plan=c.getString(0);
        }
        var lines=new ArrayList<FactCodec.MealLine>();
        try(Cursor c=db.rawQuery("SELECT row_id,product,source,product_version,unit,portion,carbs,protein,fat,kcal FROM meal_line WHERE profile=? AND id=? ORDER BY row_id LIMIT 501",new String[]{p,id})){
            while(c.moveToNext())lines.add(new FactCodec.MealLine(c.getString(0),c.getString(1),c.getString(2),c.getString(3),
                FactCodec.Unit.valueOf(c.getString(4)),decimal(c,5),new FactCodec.Nutrients(decimal(c,6),decimal(c,7),decimal(c,8),decimal(c,9))));
        }
        return new FactCodec.Meal(lines,plan);
    }
    private static FactCodec.Injection injection(SQLiteDatabase db,String p,String id){
        try(Cursor c=db.rawQuery("SELECT medication,insulin_class,recorded_units,meal_id FROM injection WHERE profile=? AND id=?",new String[]{p,id})){
            if(!c.moveToFirst())throw new IllegalStateException("Missing injection");
            return new FactCodec.Injection(c.getString(0),FactCodec.InsulinClass.valueOf(c.getString(1)),decimal(c,2),c.getString(3));
        }
    }
    Snapshot current(String p){
        var db=store.getReadableDatabase();db.beginTransaction();
        try{var result=readBase(db,p,TypedFixtureStore.state(db)[1]);db.setTransactionSuccessful();return result;}
        finally{db.endTransaction();}
    }
    Snapshot snapshot(String p,long expectedEpoch){
        if(!profile(p))throw new IllegalArgumentException("Fixture profile");
        var db=store.getReadableDatabase();db.beginTransaction();
        try{
            Snapshot result=readBase(db,p,expectedEpoch);
            db.setTransactionSuccessful();
            return result;
        }finally{db.endTransaction();}
    }
    /** Caller owns the same transaction; never nest a second transaction in a correction. */
    static Snapshot readBase(SQLiteDatabase db,String p,long expectedEpoch){
            if(!profile(p))throw new IllegalArgumentException("Fixture profile");
            long[] stamp=TypedFixtureStore.state(db);
            if(stamp[1]!=expectedEpoch)throw new EpochChanged();
            var facts=new ArrayList<FactEntry>();var readings=new ArrayList<CgmEntry>();var revisions=new HashSet<Long>();
            try(Cursor c=db.rawQuery("SELECT id,owner,kind,version,revision,occurred,confirmed FROM fact WHERE profile=? AND epoch=? ORDER BY revision LIMIT 501",new String[]{p,Long.toString(expectedEpoch)})){
                while(c.moveToNext()){
                    if(facts.size()>=500)throw new IllegalStateException("Fact snapshot limit");
                    String id=c.getString(0),owner=c.getString(1),kind=c.getString(2);
                    long rev=c.getLong(4);
                    if(rev<1||rev>stamp[0]||!revisions.add(rev))throw new IllegalStateException("Revision integrity");
                    boolean m=kind.equals("MEAL")&&owner.equals("M02"),i=kind.equals("INJECTION")&&owner.equals("M03");
                    if(!m&&!i)throw new IllegalStateException("Wrong kind owner");
                    facts.add(new FactEntry(id,owner,kind,c.getLong(3),rev,Instant.parse(c.getString(5)),Instant.parse(c.getString(6)),
                        m?meal(db,p,id):null,i?injection(db,p,id):null));
                }
            }
            try(Cursor c=db.rawQuery("SELECT "+COLS+",revision FROM cgm_reading WHERE profile=? AND epoch=? ORDER BY revision LIMIT 1001",new String[]{p,Long.toString(expectedEpoch)})){
                while(c.moveToNext()){
                    if(readings.size()>=1000)throw new IllegalStateException("CGM snapshot limit");
                    long rev=c.getLong(11);
                    if(rev<1||rev>stamp[0]||!revisions.add(rev))throw new IllegalStateException("Revision integrity");
                    readings.add(new CgmEntry(rev,CgmFixtureStore.row(c)));
                }
            }
            return new Snapshot(p,stamp[0],stamp[1],List.copyOf(facts),List.copyOf(readings),false);
    }
}
