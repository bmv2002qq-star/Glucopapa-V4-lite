package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import static org.glukopapa.v4.lite.working.WorkingCorrectionExport.clear;
import static org.glukopapa.v4.lite.working.WorkingCorrectionExport.schema;

/** Authenticated V2 snapshot inspection. Not a restore path or a runtime authority. */
final class WorkingCorrectionArchive {
    record Review(long epoch,long facts,long corrections) {}
    private final Path dir;
    private final Context context;
    WorkingCorrectionArchive(Context c)throws IOException {
        context=c.getApplicationContext();dir=WorkingBackupStage.ensure(context.getCacheDir().toPath());
    }

    byte[] create(SQLiteDatabase v2,String owner,char[] passphrase)throws IOException {
        return WorkingCorrectionExport.create(dir,v2,owner,passphrase);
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
        var checked=WorkingCorrectionExport.inspect(file,expected,version,profile);
        return new Review(checked.epoch(),checked.facts(),checked.corrections());
    }
}
