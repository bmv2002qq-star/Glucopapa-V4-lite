package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Authenticated V2 snapshot inspection. Not a restore path or a runtime authority. */
final class WorkingCorrectionArchive {
    record Review(long epoch,long facts,long corrections) {}
    private final Path dir;
    private final Context context;
    WorkingCorrectionArchive(Context c)throws IOException {
        context=c.getApplicationContext();dir=WorkingBackupStage.ensure(context.getCacheDir().toPath());
    }

    byte[] create(SQLiteDatabase v2,String owner,char[] passphrase)throws IOException {
        if(v2.getVersion()!=2 || v2.inTransaction())throw new IOException("Owned V2 snapshot required");
        synchronized(WorkingBackupStage.LOCK){
            long size=pragma(v2,"page_size"),pages=pragma(v2,"page_count");
            if(pages>WorkingBackupEnvelope.MAX_PLAIN/size)throw new IOException("V2 snapshot size");
            WorkingBackupStage.discardAbandoned(dir);
            var path=Files.createTempFile(dir,"copy-",".sqlite");
            try{
                Files.delete(path);
                v2.execSQL("VACUUM INTO ?",new Object[]{path.toString()});
                inspect(path,v2,owner);
                try(var in=Files.newInputStream(path)){
                    byte[] bytes=in.readNBytes(WorkingBackupEnvelope.MAX_PLAIN+1);
                    try{return WorkingBackupEnvelope.pack(bytes,passphrase);}
                    finally{Arrays.fill(bytes,(byte)0);}
                }
            }catch(RuntimeException e){throw new IOException("V2 backup failed",e);}
            finally{clear(path);}
        }
    }

    Review review(SQLiteDatabase v2,byte[] packed,String owner,char[] passphrase)throws IOException {
        return withVerified(v2,packed,owner,passphrase,(unused,review)->review);
    }

    interface VerifiedUse<T>{T read(SQLiteDatabase snapshot,Review review)throws IOException;}

    /** The validated bytes remain in a private read-only snapshot for this callback only. */
    <T>T withVerified(SQLiteDatabase v2,byte[] packed,String owner,char[] passphrase,VerifiedUse<T> use)throws IOException {
        if(v2.getVersion()!=2)throw new IOException("V1 is not a V2 authority");
        synchronized(WorkingBackupStage.LOCK) {
            WorkingBackupStage.discardAbandoned(dir);
            byte[] data=WorkingBackupEnvelope.unpack(packed,passphrase);
            Path file=null;
            try{
                file=Files.createTempFile(dir,"preview-",".sqlite");
                Files.write(file,data);
                var review=inspect(file,v2,owner);
                try(var source=SQLiteDatabase.openDatabase(file.toString(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
                    return use.read(source,review);
                }
            }finally{Arrays.fill(data,(byte)0);if(file!=null)clear(file);}
        }
    }

    private static Review inspect(Path file,SQLiteDatabase v2,String profile)throws IOException{
        return inspect(file,schema(v2),2,profile);
    }

    /** Converts only authenticated and validated bytes; never changes or replaces live data. */
    byte[] convertLegacy(SQLiteDatabase v2,byte[] legacy,String profile,char[] passphrase)throws IOException {
        if(v2.getVersion()!=2 || v2.inTransaction())throw new IOException("Owned V2 authority required");
        synchronized(WorkingBackupStage.LOCK){
            WorkingBackupStage.discardAbandoned(dir);
            byte[] old=WorkingBackupEnvelope.unpack(legacy,passphrase);
            Path file=null;
            try{
                file=Files.createTempFile(dir,"preview-",".sqlite");
                Files.write(file,old);
                var initial=inspect(file,expectedV1(),1,profile);
                try(var staged=SQLiteDatabase.openDatabase(file.toString(),null,SQLiteDatabase.OPEN_READWRITE|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
                    var sql=context.getAssets().open(WorkingCorrectionMigration.ASSET)){
                    staged.setForeignKeyConstraintsEnabled(true);
                    staged.beginTransaction();
                    try{
                        WorkingCorrectionMigration.apply(staged,sql);
                        staged.setVersion(2);staged.setTransactionSuccessful();
                    }finally{staged.endTransaction();}
                }
                if(!initial.equals(inspect(file,v2,profile)))throw new IOException("Conversion altered original evidence");
                try(var stream=Files.newInputStream(file)){
                    var converted=stream.readNBytes(WorkingBackupEnvelope.MAX_PLAIN+1);
                    try{return WorkingBackupEnvelope.pack(converted,passphrase);}
                    finally{Arrays.fill(converted,(byte)0);}
                }
            }catch(RuntimeException e){throw new IOException("V1 conversion failed",e);}
            finally{Arrays.fill(old,(byte)0);if(file!=null)clear(file);}
        }
    }

    private List<String> expectedV1()throws IOException{
        try(var database=SQLiteDatabase.create(null);
            var asset=context.getAssets().open("v4-working-ledger-v1.sql")) {
            byte[] bytes=asset.readNBytes(16_385);
            if(bytes.length==0 || bytes.length>16_384)throw new IOException("V1 schema unavailable");
            for(String statement:new String(bytes,java.nio.charset.StandardCharsets.UTF_8).split("(?m)^-- @statement$"))
                if(!statement.isBlank())database.execSQL(statement.trim());
            return schema(database);
        }
    }

    private static Review inspect(Path file,List<String> expected,int version,String profile)throws IOException{
        if(Files.size(file)>WorkingBackupEnvelope.MAX_PLAIN)throw new IOException("Snapshot size");
        try(var db=SQLiteDatabase.openDatabase(file.toString(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
            if(db.getVersion()!=version || !schema(db).equals(expected))throw new IOException("Unexpected V"+version+" schema");
            try(var check=db.rawQuery("PRAGMA quick_check(1)",null)){
                if(!check.moveToFirst() || !"ok".equals(check.getString(0)) || check.moveToNext())throw new IOException("Broken SQLite snapshot");
            }
            try(var check=db.rawQuery("PRAGMA foreign_key_check",null)){
                if(check.moveToFirst())throw new IOException("Broken links");
            }
            long epoch,revision;
            try(var q=db.rawQuery("SELECT profile_id,epoch,revision FROM core_profile LIMIT 2",null)){
                if(!q.moveToFirst() || !profile.equals(q.getString(0)))throw new IOException("Unowned archive");
                epoch=q.getLong(1);revision=q.getLong(2);
                if(q.moveToNext() || epoch<0 || epoch>CoreFactLedger.MAX_SAFE || revision<0 || revision>CoreFactLedger.MAX_SAFE)
                    throw new IOException("Invalid profile head");
            }
            long facts=0;
            var baseLinks=new HashMap<String,String>();
            var baseKinds=new HashMap<String,CoreFactLedger.Kind>();
            var mealReferences=new java.util.HashSet<String>();
            try(var q=db.rawQuery("SELECT profile_id,fact_id,owner,kind,epoch,revision,request_id,request_digest,"
                +"occurred_at_utc,confirmed_at_utc,meal_fact_id,payload FROM core_fact ORDER BY revision",null)){
                while(q.moveToNext()){
                    if(!profile.equals(q.getString(0)) || q.getLong(5)!=++facts || q.getLong(4)>epoch)
                        throw new IOException("Unexpected fact scope");
                    String id=q.getString(1);var kind=CoreFactLedger.Kind.valueOf(q.getString(3));
                    if(!id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))throw new IOException("Invalid fact ID");
                    byte[] data=q.getBlob(11);
                    var nativeValue=WorkingFactPayload.decode(data);
                    String link=q.getString(10);
                    if(kind==CoreFactLedger.Kind.MEAL) {
                        if(!(nativeValue instanceof WorkingFactPayload.MealFact) || link!=null)throw new IOException("Base meal mismatch");
                    }else if(!(nativeValue instanceof WorkingFactPayload.InjectionFact i) || !Objects.equals(i.injection().mealFactId(),link)
                       || (link!=null && baseKinds.get(link)!=CoreFactLedger.Kind.MEAL))throw new IOException("Base injection mismatch");
                    if(link!=null)mealReferences.add(link);
                    var envelope=new CoreFactLedger.Command(new CoreFactLedger.Scope(profile,q.getString(2),q.getLong(4),q.getString(6)),
                        kind,Instant.parse(q.getString(8)),Instant.parse(q.getString(9)),link,data);
                    if(!CoreFactLedger.digest(envelope).equals(q.getString(7)))throw new IOException("Base receipt mismatch");
                    baseLinks.put(id,link);baseKinds.put(id,kind);
                }
            }
            if(facts!=revision)throw new IOException("Incomplete base log");
            if(version==1)return new Review(epoch,facts,0);
            long corrections=0;
            var amended=new java.util.HashSet<String>();
            try(var q=db.rawQuery("SELECT e.profile_id,e.fact_id,e.fact_version,e.sequence,e.epoch,e.owner,e.kind,e.state,"
                    +"e.occurred_at_utc,e.confirmed_at_utc,e.payload,p.actor,p.request_id,p.digest,p.epoch FROM core_correction_event e "
                    +"LEFT JOIN core_correction_receipt p ON p.profile_id=e.profile_id AND p.fact_id=e.fact_id "
                    +"AND p.fact_version=e.fact_version ORDER BY e.sequence",null)){
                while(q.moveToNext()){
                    String id=q.getString(1);
                    if(!profile.equals(q.getString(0)) || q.getLong(2)!=2 || q.getLong(3)!=++corrections
                      || q.getLong(4)>epoch || q.isNull(11) || q.isNull(14) || q.getLong(4)!=q.getLong(14) || !amended.add(id))
                        throw new IOException("Incomplete or unsupported correction");
                    var kind=FactIntent.Kind.valueOf(q.getString(6));
                    if(baseKinds.get(id)!=CoreFactLedger.Kind.valueOf(kind.name()))throw new IOException("Unknown correction target");
                    var state=CorrectionCodec.State.valueOf(q.getString(7));
                    CorrectionCodec.Replacement replacement=null;Instant occurrence=null;
                    if(state==CorrectionCodec.State.CONFIRMED){
                        var value=WorkingFactPayload.decode(q.getBlob(10));occurrence=Instant.parse(q.getString(8));
                        if(value instanceof WorkingFactPayload.MealFact m)replacement=new CorrectionCodec.Meal(m.meal());
                        else if(value instanceof WorkingFactPayload.InjectionFact i && Objects.equals(baseLinks.get(id),i.injection().mealFactId()))
                            replacement=new CorrectionCodec.Injection(i.injection());
                        else throw new IOException("Unsupported replacement link");
                    }else if(!q.isNull(8) || !q.isNull(10) || (kind==FactIntent.Kind.MEAL && mealReferences.contains(id)))
                        throw new IOException("Unsafe void");
                    var key=new CorrectionCodec.Key(profile,CorrectionCodec.Actor.valueOf(q.getString(11)),q.getString(12),q.getLong(14));
                    if(key.actor()!=CorrectionCodec.Actor.M01)throw new IOException("Unsupported actor");
                    var request=new CorrectionCodec.Request(key,id,CorrectionCodec.Actor.valueOf(q.getString(5)),kind,1,state,
                        Instant.parse(q.getString(9)),occurrence,replacement);
                    if(!CorrectionCodec.digest(request).equals(q.getString(13)))throw new IOException("Correction receipt mismatch");
                }
            }
            try(var q=db.rawQuery("SELECT count(*) FROM core_correction_receipt",null)){
                if(!q.moveToFirst() || q.getLong(0)!=corrections)throw new IOException("Unexpected extra receipt");
            }
            return new Review(epoch,facts,corrections);
        }catch(RuntimeException e){throw new IOException("Unsupported V2 snapshot",e);}
    }

    private static long pragma(SQLiteDatabase db,String pragma)throws IOException{
        try(var q=db.rawQuery("PRAGMA "+pragma,null)){
            if(!q.moveToFirst() || q.getLong(0)<=0)throw new IOException("V2 snapshot bound unavailable");
            return q.getLong(0);
        }
    }

    private static List<String> schema(SQLiteDatabase d) {
        var out=new ArrayList<String>();
        try(var q=d.rawQuery("SELECT type,name,tbl_name,sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name!='android_metadata' ORDER BY type,name",null)){
            while(q.moveToNext())for(int i=0;i<4;i++)out.add(q.isNull(i)?"":q.getString(i));
        }
        return out;
    }

    private static void clear(Path p)throws IOException{
        Files.deleteIfExists(p);
        for(String suffix:List.of("-journal","-wal","-shm"))Files.deleteIfExists(Path.of(p+suffix));
    }
}
