package org.glukopapa.v4.lite.g0.core;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.math.BigDecimal;
import java.util.UUID;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.core.FactService;

/** Unexported synthetic fixture storage only. No medical data, restore UI or treatment decisions. */
final class TypedFixtureStore extends SQLiteOpenHelper implements FactService.Store {
    static final String DB="g0_typed_fixture.db";
    private static final long MAX=9007199254740991L;
    enum Fault { NONE, AFTER_FACT, AFTER_RECEIPT }
    private final Fault fault;
    TypedFixtureStore(Context c){this(c,Fault.NONE);}
    TypedFixtureStore(Context c,Fault fault){super(c,DB,null,5);this.fault=fault;}
    @Override public void onConfigure(SQLiteDatabase db){db.setForeignKeyConstraintsEnabled(true);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE state(id INTEGER PRIMARY KEY CHECK(id=1),revision INTEGER NOT NULL CHECK(revision>=0),epoch INTEGER NOT NULL CHECK(epoch>=0))");
        db.execSQL("INSERT INTO state VALUES(1,0,0)");
        db.execSQL("CREATE TABLE fact(profile TEXT NOT NULL,id TEXT NOT NULL,owner TEXT NOT NULL,kind TEXT NOT NULL CHECK(kind IN('MEAL','INJECTION')),epoch INTEGER NOT NULL,version INTEGER NOT NULL CHECK(version=1),occurred TEXT NOT NULL,confirmed TEXT NOT NULL,revision INTEGER NOT NULL UNIQUE,PRIMARY KEY(profile,id))");
        db.execSQL("CREATE TABLE meal(profile TEXT NOT NULL,id TEXT NOT NULL,plan_id TEXT,PRIMARY KEY(profile,id),FOREIGN KEY(profile,id) REFERENCES fact(profile,id))");
        db.execSQL("CREATE TABLE meal_line(profile TEXT NOT NULL,id TEXT NOT NULL,row_id TEXT NOT NULL,product TEXT NOT NULL,source TEXT NOT NULL,product_version TEXT NOT NULL,unit TEXT NOT NULL,portion TEXT NOT NULL,carbs TEXT,protein TEXT,fat TEXT,kcal TEXT,PRIMARY KEY(profile,id,row_id),FOREIGN KEY(profile,id) REFERENCES meal(profile,id))");
        db.execSQL("CREATE TABLE injection(profile TEXT NOT NULL,id TEXT NOT NULL,medication TEXT NOT NULL,insulin_class TEXT NOT NULL,recorded_units TEXT NOT NULL,meal_id TEXT,PRIMARY KEY(profile,id),FOREIGN KEY(profile,id) REFERENCES fact(profile,id),FOREIGN KEY(profile,meal_id) REFERENCES meal(profile,id))");
        db.execSQL("CREATE TABLE receipt(profile TEXT NOT NULL,owner TEXT NOT NULL,epoch INTEGER NOT NULL,request_id TEXT NOT NULL,digest TEXT NOT NULL,fact_id TEXT NOT NULL,revision INTEGER NOT NULL,PRIMARY KEY(profile,owner,epoch,request_id),FOREIGN KEY(profile,fact_id) REFERENCES fact(profile,id))");
        UnifiedFixture.createCgmTable(db);
        CorrectionFixtureStore.createTables(db);
        SettingsFixtureStore.createTables(db);
        RestoreRequestGuard.create(db);
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next){
        if(old==1&&next>=2){UnifiedFixture.createCgmTable(db);old=2;}
        if(old==2&&next>=3){CorrectionFixtureStore.createTables(db);old=3;}
        if(old==3&&next>=4){SettingsFixtureStore.createTables(db);old=4;}
        if(old==4&&next==5){RestoreRequestGuard.create(db);return;}
        throw new IllegalStateException("Unsupported fixture migration");
    }
    private static FactService.Error error(FactService.Code c){return new FactService.Error(c);}
    private static boolean fixtureId(String s){return s!=null&&s.matches("synthetic-[A-Za-z0-9_-]{1,100}");}
    private static boolean scope(FactIntent.Key k){
        return k!=null&&("synthetic-p1".equals(k.profile())||"synthetic-p2".equals(k.profile()))&&fixtureId(k.requestId())&&
            ("M02".equals(k.owner())||"M03".equals(k.owner()));
    }
    private static String dec(BigDecimal n){return n==null?null:n.stripTrailingZeros().toPlainString();}
    static long[] state(SQLiteDatabase db){
        try(Cursor c=db.rawQuery("SELECT revision,epoch FROM state WHERE id=1",null)){
            if(!c.moveToFirst())throw new IllegalStateException("Missing state");
            return new long[]{c.getLong(0),c.getLong(1)};
        }
    }
    private static FactService.Committed prior(SQLiteDatabase db,FactIntent.Key k){
        try(Cursor c=db.rawQuery("SELECT r.digest,r.fact_id,f.version,r.revision FROM receipt r JOIN fact f ON r.profile=f.profile AND r.fact_id=f.id AND r.owner=f.owner AND r.epoch=f.epoch AND r.revision=f.revision WHERE r.profile=? AND r.owner=? AND r.epoch=? AND r.request_id=?",
                new String[]{k.profile(),k.owner(),Long.toString(k.epoch()),k.requestId()})){
            if(!c.moveToFirst())return null;
            return new FactService.Committed(new FactIntent.Receipt(k,c.getString(0),FactIntent.Outcome.COMMITTED,c.getString(1),c.getLong(2)),c.getLong(3));
        }
    }
    private static boolean validFixture(FactService.Validated v){
        if(v==null||!scope(v.key()))return false;
        String draft;
        if(v.kind()==FactIntent.Kind.MEAL&&v.payload() instanceof FactService.MealInput m&&v.key().owner().equals("M02")){
            if(m.meal()==null||(m.meal().planId()!=null&&!fixtureId(m.meal().planId())))return false;
            for(var row:m.meal().items())if(!fixtureId(row.rowId())||!fixtureId(row.productId())||!fixtureId(row.source())||!fixtureId(row.version()))return false;
            draft=FactCodec.mealDigest(m.meal(),v.occurred());
        }else if(v.kind()==FactIntent.Kind.INJECTION&&v.payload() instanceof FactService.InjectionInput i&&v.key().owner().equals("M03")){
            if(i.injection()==null||!fixtureId(i.injection().medicationId())||
                (i.injection().mealFactId()!=null&&!fixtureId(i.injection().mealFactId())))return false;
            draft=FactCodec.injectionDigest(i.injection(),v.occurred());
        }else return false;
        return FactCodec.confirmedDigest(v.key(),v.kind(),draft,v.occurred(),v.confirmed()).equals(v.digest());
    }
    static boolean historicalRequest(SQLiteDatabase db,String profile,String actor,long epoch,String id){
        if(RestoreRequestGuard.contains(db,profile,actor,id))return true;
        try(var c=db.rawQuery("SELECT 1 FROM receipt WHERE profile=? AND owner=? AND epoch<>? AND request_id=? UNION ALL SELECT 1 FROM correction_receipt WHERE profile=? AND actor=? AND epoch<>? AND request_id=? LIMIT 1",
            new String[]{profile,actor,Long.toString(epoch),id,profile,actor,Long.toString(epoch),id})){return c.moveToFirst();}
    }
    private static boolean mealExists(SQLiteDatabase db,FactIntent.Key k,String id){
        try(Cursor c=db.rawQuery("SELECT 1 FROM meal m JOIN fact f ON m.profile=f.profile AND m.id=f.id WHERE m.profile=? AND m.id=? AND f.epoch=? AND f.kind='MEAL' AND f.owner='M02' AND COALESCE((SELECT h.state FROM correction_history h WHERE h.profile=f.profile AND h.id=f.id AND h.epoch=f.epoch ORDER BY h.version DESC LIMIT 1),'CONFIRMED')='CONFIRMED'",
            new String[]{k.profile(),id,Long.toString(k.epoch())})){return c.moveToFirst();}
    }
    @Override public FactService.Response commit(FactService.Validated v){
        if(!validFixture(v))return error(FactService.Code.INVALID_INPUT);
        FactIntent.Key k=v.key();
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try{
            long[] s=state(db);
            if(s[1]!=k.epoch()||historicalRequest(db,k.profile(),k.owner(),k.epoch(),k.requestId()))return error(FactService.Code.UNKNOWN_OUTCOME);
            if(CorrectionFixtureStore.hasCorrectionRequest(db,k.profile(),k.owner(),k.epoch(),k.requestId()))
                return error(FactService.Code.CONFLICT);
            var previous=prior(db,k);
            if(previous!=null)return previous.receipt().digest().equals(v.digest())?previous:error(FactService.Code.CONFLICT);
            if(s[0]>=MAX)throw new IllegalStateException("Revision exhausted");
            if(v.payload() instanceof FactService.InjectionInput i&&i.injection().mealFactId()!=null&&
               !mealExists(db,k,i.injection().mealFactId()))return error(FactService.Code.INVALID_INPUT);
            long revision=s[0]+1;
            String id="synthetic-"+UUID.randomUUID();
            db.execSQL("INSERT INTO fact VALUES(?,?,?,?,?,?,?,?,?)",new Object[]{k.profile(),id,k.owner(),v.kind().name(),k.epoch(),1,v.occurred().toString(),v.confirmed().toString(),revision});
            if(v.payload() instanceof FactService.MealInput m){
                db.execSQL("INSERT INTO meal VALUES(?,?,?)",new Object[]{k.profile(),id,m.meal().planId()});
                for(var row:m.meal().items()){
                    var n=row.nutrients();
                    db.execSQL("INSERT INTO meal_line VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{k.profile(),id,row.rowId(),row.productId(),row.source(),row.version(),row.unit().name(),dec(row.portion()),dec(n.carbsG()),dec(n.proteinG()),dec(n.fatG()),dec(n.kcal())});
                }
            }else if(v.payload() instanceof FactService.InjectionInput i){
                var x=i.injection();
                db.execSQL("INSERT INTO injection VALUES(?,?,?,?,?,?)",new Object[]{k.profile(),id,x.medicationId(),x.insulinClass().name(),dec(x.recordedUnits()),x.mealFactId()});
            }
            if(fault==Fault.AFTER_FACT)throw new IllegalStateException("Fixture fault after fact");
            db.execSQL("UPDATE state SET revision=? WHERE id=1",new Object[]{revision});
            db.execSQL("INSERT INTO receipt VALUES(?,?,?,?,?,?,?)",new Object[]{k.profile(),k.owner(),k.epoch(),k.requestId(),v.digest(),id,revision});
            if(fault==Fault.AFTER_RECEIPT)throw new IllegalStateException("Fixture fault after receipt");
            db.setTransactionSuccessful();
            return new FactService.Committed(new FactIntent.Receipt(k,v.digest(),FactIntent.Outcome.COMMITTED,id,1L),revision);
        }finally{db.endTransaction();}
    }
    @Override public FactService.Response lookup(FactIntent.Key k){
        if(!scope(k))return error(FactService.Code.DENIED);
        SQLiteDatabase db=getReadableDatabase();db.beginTransaction();
        try{
            if(state(db)[1]!=k.epoch()||historicalRequest(db,k.profile(),k.owner(),k.epoch(),k.requestId()))return error(FactService.Code.UNKNOWN_OUTCOME);
            var previous=prior(db,k);
            db.setTransactionSuccessful();
            return previous==null?error(FactService.Code.NOT_AVAILABLE):previous;
        }finally{db.endTransaction();}
    }
}
