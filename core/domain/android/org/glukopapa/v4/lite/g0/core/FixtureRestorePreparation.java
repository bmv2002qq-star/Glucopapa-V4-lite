package org.glukopapa.v4.lite.g0.core;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.util.Objects;

/** Offline restore preparation only. Original receipt epochs and hashes are never rewritten. */
final class FixtureRestorePreparation {
    static final long MAX=9007199254740991L;
    record Plan(FixtureBackup.Stamp source,long liveRevision,long liveEpoch,long nextRevision,long nextEpoch,
                int meals,int injections,int voided,int cgm,int settings,int createReceipts,int correctionReceipts){}
    private static long checkedNext(long a,long b){
        if(a<0||b<0||Math.max(a,b)>=MAX)throw new IllegalStateException("Restore generation exhausted");
        return Math.max(a,b)+1;
    }
    private static int count(SQLiteDatabase db,String table){
        try(var c=db.rawQuery("SELECT count(*) FROM "+table,null)){
            if(!c.moveToFirst()||c.getLong(0)>10000)throw new IllegalStateException("Restore row limit");
            return c.getInt(0);
        }
    }
    static Plan prepare(FixtureBackup backup,TypedFixtureStore live)throws IOException{
        Objects.requireNonNull(backup);Objects.requireNonNull(live);
        synchronized(RegistryState.class){
            try(var candidate=backup.extract(live);
                var db=SQLiteDatabase.openDatabase(candidate.path().toString(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
                var stamp=candidate.stamp();
                RestoreReceiptAudit.verify(db,stamp.revision(),stamp.epoch());
                long[] current=TypedFixtureStore.state(live.getReadableDatabase());
                int meals=0,injections=0,voided=0,cgm=0,settings=0;
                for(String p:java.util.List.of("synthetic-p1","synthetic-p2")){
                    var facts=CorrectionFixtureStore.readCurrent(db,p,stamp.epoch());
                    for(var f:facts.facts()){
                        if(f.kind()==org.glukopapa.v4.lite.contract.FactIntent.Kind.MEAL)meals++;else injections++;
                        if(f.state()==org.glukopapa.v4.lite.correction.CorrectionCodec.State.VOIDED)voided++;
                    }
                    cgm+=facts.cgm().size();
                    if(SettingsFixtureStore.read(db,p,stamp.epoch()).effective()!=null)settings++;
                }
                return new Plan(stamp,current[0],current[1],checkedNext(current[0],stamp.revision()),
                    checkedNext(current[1],stamp.epoch()),meals,injections,voided,cgm,settings,count(db,"receipt"),count(db,"correction_receipt"));
            }
        }
    }
    /** Future publication must compare this stamp under its own write transaction. Not a commit token. */
    static boolean matchesLive(Plan plan,TypedFixtureStore live){
        long[] current=TypedFixtureStore.state(live.getReadableDatabase());
        return plan!=null&&plan.liveRevision()==current[0]&&plan.liveEpoch()==current[1];
    }
}
