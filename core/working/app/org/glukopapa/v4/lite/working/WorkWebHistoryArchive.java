package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.File;
import java.util.Objects;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.XdripSgvAdapter;

/** Separate, owner-approved archive. Not CGM authority, journal, backup or a model input. */
final class WorkWebHistoryArchive extends SQLiteOpenHelper {
    private static final String TABLE="isolated_web_sgv";
    record Save(boolean conflict,int added,int same){}
    record Point(long measuredMs,int mgDl){}
    record Window(java.util.List<Point> points,boolean clipped){
        Window {points=java.util.List.copyOf(points);}
    }
    Window recent(long epoch,long now,Context context){
        if(epoch<0||now<=86_400_000L)throw new IllegalArgumentException("Invalid history cut");
        if(!new File(context.getNoBackupFilesDir(),"isolated-web-sgv-v1.sqlite").isFile())
            return new Window(java.util.List.of(),false);
        var points=new java.util.ArrayList<Point>();
        try(var q=getReadableDatabase().query(TABLE,new String[]{"measured_ms","mgdl"},
                "profile=? AND epoch=? AND measured_ms>=? AND measured_ms<=?",
                new String[]{WorkingOwnerState.PROFILE,Long.toString(epoch),Long.toString(now-86_400_000L),Long.toString(now)},
                null,null,"measured_ms DESC","289")){
            while(q.moveToNext()){
                if(points.size()==288)return new Window(points,true);
                points.add(new Point(q.getLong(0),q.getInt(1)));
            }
        }
        return new Window(points,false);
    }
    WorkWebHistoryArchive(Context c){
        super(c,new File(c.getNoBackupFilesDir(),"isolated-web-sgv-v1.sqlite").getAbsolutePath(),null,1);
    }
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE "+TABLE+" (profile TEXT NOT NULL, epoch INTEGER NOT NULL CHECK(epoch>=0),"
            +" measured_ms INTEGER NOT NULL CHECK(measured_ms>0), received_ms INTEGER NOT NULL CHECK(received_ms>=measured_ms),"
            +" mgdl INTEGER NOT NULL CHECK(mgdl BETWEEN 28 AND 540), trend TEXT,"
            +" origin TEXT NOT NULL CHECK(origin='xdrip-local-web-v1'), PRIMARY KEY(profile,epoch,measured_ms)) WITHOUT ROWID");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to){throw new IllegalStateException("No archive migration");}
    Save save(long epoch,XdripSgvAdapter.HistoryReview review){
        if(epoch<0||review==null||review.historyProven()||review.state()!=XdripSgvAdapter.HistoryState.MATCHED_UNVERIFIED
                ||review.readings().isEmpty()||review.readings().size()>288)throw new IllegalArgumentException("Unsupported history");
        var db=getWritableDatabase();db.beginTransaction();
        try{
            int added=0,same=0;
            for(var row:review.readings()){
                var raw=row.raw();
                if(row.quality()!=CgmIntake.Quality.UNVERIFIED_SOURCE||row.normalizedMmolL()!=null
                   ||!XdripSgvAdapter.SOURCE.equals(row.key().sourceId())||!WorkingOwnerState.PROFILE.equals(row.key().profile())
                   ||raw.unit()!=CgmIntake.Unit.MG_DL)throw new IllegalArgumentException("Unsupported source");
                int mgdl=raw.value().intValueExact();long stamp=raw.measured().toEpochMilli();
                try(var prior=db.query(TABLE,new String[]{"mgdl","trend"},"profile=? AND epoch=? AND measured_ms=?",
                        new String[]{WorkingOwnerState.PROFILE,Long.toString(epoch),Long.toString(stamp)},null,null,null)){
                    if(prior.moveToFirst()){
                        if(prior.getInt(0)!=mgdl||!Objects.equals(prior.getString(1),raw.trend()))return new Save(true,0,0);
                        same++;continue;
                    }
                }
                var v=new ContentValues();v.put("profile",WorkingOwnerState.PROFILE);v.put("epoch",epoch);
                v.put("measured_ms",stamp);v.put("received_ms",row.received().toEpochMilli());v.put("mgdl",mgdl);
                v.put("trend",raw.trend());v.put("origin",XdripSgvAdapter.SOURCE);db.insertOrThrow(TABLE,null,v);added++;
            }
            db.setTransactionSuccessful();return new Save(false,added,same);
        }finally{db.endTransaction();}
    }
}
