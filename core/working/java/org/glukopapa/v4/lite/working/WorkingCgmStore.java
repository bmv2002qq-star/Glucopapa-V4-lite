package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * CORE-private raw history. No adapter calls this class yet. A provenance object describes
 * evidence from a future independently approved adapter; constructing it does not authenticate it.
 * Display-only readings and unauthenticated loopback replies are not raw-history inputs.
 */
final class WorkingCgmStore extends SQLiteOpenHelper {
    // Old files lack a full source identity. Leave them untouched and never adopt their rows.
    static final String DB="core-cgm-raw-v2.sqlite";
    static final int MAX_ROWS=256;
    private static final String CHANNEL="verified-sgv-history-v2";
    enum Unit { MG_DL, MMOL_L }
    enum Disposition { INSERTED, DUPLICATE, CONFLICT }
    enum BatchState { APPLIED, INVALID_BATCH, CONFLICT }
    record BatchResult(BatchState state,int inserted,int duplicates) {}
    record Source(String pkg,String authority,String certificate,long version,String release,String apkDigest) {
        Source {
            if(pkg==null || !pkg.matches("[a-zA-Z0-9_.]{3,180}")
                || authority==null || !authority.matches("[a-zA-Z0-9_.]{3,200}")
                || certificate==null || !certificate.matches("[a-f0-9]{64}") || version<=0
                || release==null || !release.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,79}")
                || apkDigest==null || !apkDigest.matches("[a-f0-9]{64}"))
                throw new IllegalArgumentException("Incomplete bound source");
        }
    }
    record Sample(String event,BigDecimal raw,Unit unit,long measuredMs,long receivedMs) {
        Sample {
            checkText(event);
            Objects.requireNonNull(raw);Objects.requireNonNull(unit);
            if(raw.scale() < -8)throw new IllegalArgumentException("Unsupported raw exponent");
            if(raw.scale()<0)raw=raw.setScale(0);
            if(raw.signum()<=0 || raw.precision()>24 || raw.scale()>12
                || measuredMs<=0 || receivedMs<measuredMs)
                throw new IllegalArgumentException("Unsupported raw reading");
        }
    }
    private static final String[] COLUMNS={"event_id","raw_value","unit","measured_ms","received_ms","package_name",
        "authority","certificate","source_version","source_release","source_apk"};
    WorkingCgmStore(Context c){super(c.getApplicationContext(),DB,null,2);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE cgm_reading (profile TEXT NOT NULL, channel TEXT NOT NULL, event_id TEXT NOT NULL,"
            +" raw_value TEXT NOT NULL, unit TEXT NOT NULL CHECK(unit IN ('MG_DL','MMOL_L')), measured_ms INTEGER NOT NULL,"
            +" received_ms INTEGER NOT NULL CHECK(received_ms>=measured_ms AND measured_ms>0), package_name TEXT NOT NULL,"
            +" authority TEXT NOT NULL, certificate TEXT NOT NULL CHECK(length(certificate)=64), source_version INTEGER NOT NULL, source_release TEXT NOT NULL, source_apk TEXT NOT NULL CHECK(length(source_apk)=64),"
            +" PRIMARY KEY(profile,channel,package_name,authority,event_id)) WITHOUT ROWID");
        db.execSQL("CREATE INDEX cgm_window ON cgm_reading(profile,channel,package_name,authority,certificate,source_version,source_release,source_apk,measured_ms DESC,event_id DESC)");
        db.execSQL("CREATE TRIGGER cgm_immutable BEFORE UPDATE ON cgm_reading BEGIN SELECT RAISE(ABORT,'immutable CGM fact'); END");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {
        throw new IllegalStateException("CGM migration not verified");
    }

    Disposition remember(String profile,Source source,Sample sample) {
        checkText(profile);Objects.requireNonNull(source);Objects.requireNonNull(sample);
        var db=getWritableDatabase();
        db.beginTransaction();
        try {
            var result=rememberInTransaction(db,profile,source,sample);
            db.setTransactionSuccessful();
            return result;
        } finally { db.endTransaction(); }
    }

    /** One all-or-nothing bounded batch from one already-approved source; never an authentication step. */
    BatchResult rememberBatch(String profile,Source source,List<Sample> samples) {
        checkText(profile);Objects.requireNonNull(source);
        if(samples==null || samples.isEmpty() || samples.size()>MAX_ROWS)
            return new BatchResult(BatchState.INVALID_BATCH,0,0);
        var events=new HashSet<String>();
        var snapshot=new ArrayList<Sample>();
        for(var sample:samples) {
            if(sample==null || snapshot.size()==MAX_ROWS || !events.add(sample.event()))
                return new BatchResult(BatchState.INVALID_BATCH,0,0);
            snapshot.add(sample);
        }
        if(snapshot.isEmpty())return new BatchResult(BatchState.INVALID_BATCH,0,0);
        var db=getWritableDatabase();
        db.beginTransaction();
        try {
            int inserted=0,duplicates=0;
            for(var sample:snapshot) {
                switch(rememberInTransaction(db,profile,source,sample)) {
                    case INSERTED -> inserted++;
                    case DUPLICATE -> duplicates++;
                    case CONFLICT -> { return new BatchResult(BatchState.CONFLICT,0,0); }
                }
            }
            db.setTransactionSuccessful();
            return new BatchResult(BatchState.APPLIED,inserted,duplicates);
        } finally { db.endTransaction(); }
    }

    private static Disposition rememberInTransaction(SQLiteDatabase db,String profile,Source source,Sample sample) {
        try(var c=db.query("cgm_reading",COLUMNS,"profile=? AND channel=? AND package_name=? AND authority=? AND event_id=?",
                new String[]{profile,CHANNEL,source.pkg(),source.authority(),sample.event()},null,null,null,"1")){
            if(c.moveToFirst()) {
                var previous=fromCursor(c);
                boolean replay=previous.source().equals(source) && previous.sample().unit()==sample.unit()
                    && previous.sample().measuredMs()==sample.measuredMs()
                    && previous.sample().raw().compareTo(sample.raw())==0;
                return replay?Disposition.DUPLICATE:Disposition.CONFLICT;
            }
        }
        var row=new ContentValues();
        row.put("profile",profile);row.put("channel",CHANNEL);row.put("event_id",sample.event());
        row.put("raw_value",sample.raw().toPlainString());row.put("unit",sample.unit().name());
        row.put("measured_ms",sample.measuredMs());row.put("received_ms",sample.receivedMs());
        row.put("package_name",source.pkg());row.put("authority",source.authority());
        row.put("certificate",source.certificate());row.put("source_version",source.version());
        row.put("source_release",source.release());row.put("source_apk",source.apkDigest());
        db.insertOrThrow("cgm_reading",null,row);
        return Disposition.INSERTED;
    }

    // Describes only rows in this local database and source scope; never proves upstream coverage.
    record LocalWindow(List<Sample> samples,boolean truncated) {
        LocalWindow { samples=List.copyOf(samples); }
    }
    LocalWindow window(String profile,Source source,long fromInclusive,long toExclusive,int limit) {
        checkText(profile);Objects.requireNonNull(source);
        if(fromInclusive<=0 || toExclusive<=fromInclusive || limit<1 || limit>MAX_ROWS)
            throw new IllegalArgumentException("Invalid history window");
        var args=new String[]{profile,CHANNEL,source.pkg(),source.authority(),source.certificate(),
            Long.toString(source.version()),source.release(),source.apkDigest(),Long.toString(fromInclusive),Long.toString(toExclusive)};
        var readings=new ArrayList<Sample>();
        try(var c=getReadableDatabase().query("cgm_reading",COLUMNS,
            "profile=? AND channel=? AND package_name=? AND authority=? AND certificate=? AND source_version=? AND source_release=? AND source_apk=?"
            +" AND measured_ms>=? AND measured_ms<?",args,null,null,"measured_ms DESC,event_id DESC",Integer.toString(limit+1))){
            while(c.moveToNext()){
                if(readings.size()==limit)return new LocalWindow(readings,true);
                readings.add(fromCursor(c).sample());
            }
        }
        return new LocalWindow(readings,false);
    }
    private record Saved(Source source,Sample sample){}
    private static Saved fromCursor(Cursor c){
        return new Saved(new Source(c.getString(5),c.getString(6),c.getString(7),c.getLong(8),c.getString(9),c.getString(10)),
            new Sample(c.getString(0),new BigDecimal(c.getString(1)),Unit.valueOf(c.getString(2)),c.getLong(3),c.getLong(4)));
    }
    private static void checkText(String text) {
        if(text==null || !text.matches("[A-Za-z0-9_.:-]{1,128}"))throw new IllegalArgumentException("Invalid identifier");
    }
}
