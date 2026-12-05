package org.glukopapa.v4.lite.g0.core;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

/** Private TEST settings only. No effectiveSettings IPC or therapeutic consumption. */
final class SettingsFixtureStore {
    static final long MAX=9007199254740991L;
    private final TypedFixtureStore store;
    SettingsFixtureStore(TypedFixtureStore store){this.store=Objects.requireNonNull(store);}
    // Each nullable number is an explicitly recorded synthetic input; absence means unknown.
    record Values(String zone,BigDecimal targetMmolL,BigDecimal carbsGPerUnit,BigDecimal sensitivityMmolLPerUnit){
        Values{
            if(zone==null||!ZoneId.getAvailableZoneIds().contains(zone))throw new IllegalArgumentException("Unknown timezone");
            targetMmolL=number(targetMmolL);carbsGPerUnit=number(carbsGPerUnit);sensitivityMmolLPerUnit=number(sensitivityMmolLPerUnit);
        }
    }
    record Version(String profile,long epoch,long version,long revision,Instant confirmedAt,Values values){}
    record Snapshot(String profile,long epoch,long revision,Version effective){}
    enum Status{COMMITTED,UNCHANGED,CONFLICT,EPOCH_CHANGED}
    record Result(Status status,Snapshot snapshot){}
    enum Fault{NONE,AFTER_HISTORY,AFTER_REVISION}
    static void createTables(SQLiteDatabase db){
        db.execSQL("CREATE TABLE settings_history(profile TEXT NOT NULL CHECK(profile IN('synthetic-p1','synthetic-p2')),epoch INTEGER NOT NULL CHECK(epoch>=0),version INTEGER NOT NULL CHECK(version>=1),revision INTEGER NOT NULL UNIQUE CHECK(revision>=1),confirmed TEXT NOT NULL,zone TEXT NOT NULL,target TEXT,carb_ratio TEXT,sensitivity TEXT,PRIMARY KEY(profile,epoch,version))");
        db.execSQL("CREATE TRIGGER settings_no_update BEFORE UPDATE ON settings_history BEGIN SELECT RAISE(ABORT,'immutable settings'); END");
        db.execSQL("CREATE TRIGGER settings_no_delete BEFORE DELETE ON settings_history BEGIN SELECT RAISE(ABORT,'immutable settings'); END");
        db.execSQL("CREATE TRIGGER settings_insert_guard BEFORE INSERT ON settings_history WHEN NEW.epoch<>(SELECT epoch FROM state WHERE id=1) OR NEW.revision<>(SELECT revision+1 FROM state WHERE id=1) OR NEW.version<>COALESCE((SELECT MAX(version)+1 FROM settings_history WHERE profile=NEW.profile AND epoch=NEW.epoch),1) BEGIN SELECT RAISE(ABORT,'invalid settings stamp'); END");
    }
    private static BigDecimal number(BigDecimal n){
        if(n==null)return null;
        if(n.signum()<=0||n.precision()>32||n.scale()<-12||n.scale()>12)throw new IllegalArgumentException("Invalid number encoding");
        return n.stripTrailingZeros();
    }
    private static String decimal(BigDecimal n){return n==null?null:n.toPlainString();}
    private static BigDecimal readDecimal(Cursor c,int i){return c.isNull(i)?null:new BigDecimal(c.getString(i));}
    private static void scope(String profile,long epoch){
        if(!("synthetic-p1".equals(profile)||"synthetic-p2".equals(profile))||epoch<0||epoch>MAX)throw new IllegalArgumentException("TEST settings scope");
    }
    private static Version latest(SQLiteDatabase db,String profile,long epoch,long rev){
        try(var c=db.rawQuery("SELECT version,revision,confirmed,zone,target,carb_ratio,sensitivity FROM settings_history WHERE profile=? AND epoch=? ORDER BY version DESC LIMIT 1",
            new String[]{profile,Long.toString(epoch)})){
            if(!c.moveToFirst())return null;
            long v=c.getLong(0),r=c.getLong(1);
            if(v<1||r<v||r>rev)throw new IllegalStateException("Invalid stored settings stamp");
            return new Version(profile,epoch,v,r,Instant.parse(c.getString(2)),new Values(c.getString(3),readDecimal(c,4),readDecimal(c,5),readDecimal(c,6)));
        }
    }
    static Snapshot read(SQLiteDatabase db,String profile,long epoch){
        scope(profile,epoch);
        long[] s=TypedFixtureStore.state(db);
        if(s[1]!=epoch)throw new UnifiedFixture.EpochChanged();
        return new Snapshot(profile,epoch,s[0],latest(db,profile,epoch,s[0]));
    }
    Snapshot current(String profile){
        var db=store.getReadableDatabase();db.beginTransaction();
        try{var snap=read(db,profile,TypedFixtureStore.state(db)[1]);db.setTransactionSuccessful();return snap;}
        finally{db.endTransaction();}
    }
    Snapshot snapshot(String profile,long epoch){
        var db=store.getReadableDatabase();db.beginTransaction();
        try{var snap=read(db,profile,epoch);db.setTransactionSuccessful();return snap;}
        finally{db.endTransaction();}
    }
    Result commit(String profile,long epoch,long expectedVersion,Values values,Instant confirmed,Instant trustedNow,Fault fault){
        scope(profile,epoch);
        Objects.requireNonNull(values);Objects.requireNonNull(confirmed);Objects.requireNonNull(trustedNow);Objects.requireNonNull(fault);
        if(expectedVersion<0||expectedVersion>MAX||confirmed.isAfter(trustedNow))throw new IllegalArgumentException("Invalid settings command");
        var db=store.getWritableDatabase();db.beginTransaction();
        try{
            long[] state=TypedFixtureStore.state(db);
            if(state[1]!=epoch)return new Result(Status.EPOCH_CHANGED,null);
            var current=read(db,profile,epoch);var old=current.effective();
            long actual=old==null?0:old.version();
            if(actual!=expectedVersion||old!=null&&confirmed.isBefore(old.confirmedAt()))return new Result(Status.CONFLICT,current);
            if(old!=null&&old.values().equals(values))return new Result(Status.UNCHANGED,current);
            if(actual>=MAX||state[0]>=MAX)throw new IllegalStateException("Settings revision exhausted");
            long revision=state[0]+1,version=actual+1;
            db.execSQL("INSERT INTO settings_history VALUES(?,?,?,?,?,?,?,?,?)",new Object[]{profile,epoch,version,revision,confirmed.toString(),values.zone(),decimal(values.targetMmolL()),decimal(values.carbsGPerUnit()),decimal(values.sensitivityMmolLPerUnit())});
            if(fault==Fault.AFTER_HISTORY)throw new IllegalStateException("Injected settings history failure");
            db.execSQL("UPDATE state SET revision=? WHERE id=1",new Object[]{revision});
            if(fault==Fault.AFTER_REVISION)throw new IllegalStateException("Injected settings revision failure");
            var result=new Result(Status.COMMITTED,read(db,profile,epoch));
            db.setTransactionSuccessful();return result;
        }finally{db.endTransaction();}
    }
}
