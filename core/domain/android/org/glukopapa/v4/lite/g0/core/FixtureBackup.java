package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.util.*;

/** Private, synthetic-only consistent backup. Not a user file import or a restore operation. */
final class FixtureBackup {
    private static final int MAGIC=0x47503442, FORMAT=1, SCHEMA=5, MAX=16*1024*1024;
    private static final String NAME="g0-snapshot.gpb";
    record Stamp(long revision,long epoch,String sha256,int bytes){}
    private final Context context;
    private final Path root;
    FixtureBackup(Context c)throws IOException{
        context=c.getApplicationContext();
        root=context.getNoBackupFilesDir().toPath().resolve("g0-private-backups");
        Files.createDirectories(root);
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("Private directory required");
    }
    private static byte[] hash(byte[] b){
        try{return MessageDigest.getInstance("SHA-256").digest(b);}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static String hex(byte[] b){return HexFormat.of().formatHex(b);}
    private static byte[] limited(Path p,int max)throws IOException{
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=in.readNBytes(max+1);
            if(bytes.length==0||bytes.length>max)throw new IOException("Backup size limit");
            return bytes;
        }
    }
    private static void sync(Path p)throws IOException{
        try(var ch=FileChannel.open(p,StandardOpenOption.WRITE)){ch.force(true);}
    }
    private static void syncDir(Path p)throws IOException{
        try(var ch=FileChannel.open(p,StandardOpenOption.READ)){ch.force(true);}
    }
    private static void integrity(SQLiteDatabase db,int expectedVersion){
        try(var c=db.rawQuery("PRAGMA integrity_check",null)){
            if(!c.moveToFirst()||!"ok".equals(c.getString(0))||c.moveToNext())throw new IllegalStateException("Backup integrity");
        }
        try(var c=db.rawQuery("PRAGMA foreign_key_check",null)){
            if(c.moveToFirst())throw new IllegalStateException("Backup foreign keys");
        }
        if(db.getVersion()!=expectedVersion)throw new IllegalStateException("Backup schema version");
    }
    private static String schema(SQLiteDatabase db){return schema(db,false);}
    private static String schema(SQLiteDatabase db,boolean legacy){
        StringBuilder result=new StringBuilder();
        String filter=legacy?" AND tbl_name!='restore_request_guard'":"";
        try(var c=db.rawQuery("SELECT type,name,tbl_name,sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name!='android_metadata'"+filter+" ORDER BY type,name",null)){
            while(c.moveToNext())for(int i=0;i<4;i++){
                String s=c.getString(i);result.append(s==null?"-1:":s.length()+":"+s);
            }
        }
        return hex(hash(result.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    private static Stamp inspect(Path p,String expectedSchema,byte[] bytes,int version){
        try(var db=SQLiteDatabase.openDatabase(p.toString(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
            integrity(db,version);
            if(!schema(db).equals(expectedSchema))throw new IllegalStateException("Backup schema mismatch");
            long[] state=TypedFixtureStore.state(db);
            if(state[0]<0||state[1]<0||state[0]>9007199254740991L||state[1]>9007199254740991L)throw new IllegalStateException("Backup stamp");
            // Decode the current projections and settings for both permitted fixture profiles.
            for(String profile:List.of("synthetic-p1","synthetic-p2")){
                var facts=CorrectionFixtureStore.readCurrent(db,profile,state[1]);
                var settings=SettingsFixtureStore.read(db,profile,state[1]);
                if(facts.revision()!=state[0]||settings.revision()!=state[0])throw new IllegalStateException("Backup projection");
            }
            return new Stamp(state[0],state[1],hex(hash(bytes)),bytes.length);
        }
    }
    private String expectedSchema(TypedFixtureStore store){return schema(store.getReadableDatabase());}
    Stamp create(TypedFixtureStore store)throws IOException{
        synchronized(RegistryState.class){
            Path raw=Files.createTempFile(root,"raw-",".db"),packed=null;
            try{
                // SQLite itself makes the consistent copy; do not copy a live main file/WAL pair.
                Files.delete(raw);
                var db=store.getWritableDatabase();
                String expected=expectedSchema(store);
                db.execSQL("VACUUM INTO ?",new Object[]{raw.toString()});
                byte[] bytes=limited(raw,MAX);
                Stamp stamp=inspect(raw,expected,bytes,SCHEMA);
                packed=Files.createTempFile(root,"packed-",".tmp");
                try(var out=new DataOutputStream(Files.newOutputStream(packed))){
                    out.writeInt(MAGIC);out.writeInt(FORMAT);out.writeInt(SCHEMA);out.writeUTF(expected);
                    out.writeLong(stamp.revision());out.writeLong(stamp.epoch());out.writeInt(bytes.length);
                    out.write(hash(bytes));out.write(bytes);
                }
                sync(packed);
                Files.move(packed,root.resolve(NAME),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                syncDir(root);return stamp;
            }finally{
                Files.deleteIfExists(raw);if(packed!=null)Files.deleteIfExists(packed);
            }
        }
    }
    record Verified(Stamp stamp,Path raw) implements AutoCloseable{
        @Override public void close()throws IOException{Files.deleteIfExists(raw);}
    }
    /** One checked byte sequence, retained only in the private directory until caller closes it. */
    Verified stageVerified(TypedFixtureStore store)throws IOException{
        synchronized(RegistryState.class){
            byte[] packageBytes=limited(root.resolve(NAME),MAX+512);
            Path raw=Files.createTempFile(root,"verify-",".db");
            boolean keep=false;
            try(var in=new DataInputStream(new ByteArrayInputStream(packageBytes))){
                if(in.readInt()!=MAGIC||in.readInt()!=FORMAT)throw new IOException("Backup format");
                int version=in.readInt();
                if(version!=4&&version!=SCHEMA)throw new IOException("Unsupported private backup schema version");
                String expected=in.readUTF();
                String trusted=version==4?schema(store.getReadableDatabase(),true):expectedSchema(store);
                if(!expected.matches("[a-f0-9]{64}")||!expected.equals(trusted))throw new IOException("Backup schema");
                long revision=in.readLong(),epoch=in.readLong();
                int size=in.readInt();
                if(size<1||size>MAX)throw new IOException("Backup length");
                byte[] digest=in.readNBytes(32),bytes=in.readNBytes(size);
                if(digest.length!=32||bytes.length!=size||in.read()!=-1||!MessageDigest.isEqual(digest,hash(bytes)))throw new IOException("Backup checksum");
                Files.write(raw,bytes,StandardOpenOption.TRUNCATE_EXISTING);
                Stamp stamp=inspect(raw,expected,bytes,version);
                if(stamp.revision()!=revision||stamp.epoch()!=epoch)throw new IOException("Backup stamp mismatch");
                if(version==4){
                    try(var db=SQLiteDatabase.openDatabase(raw.toString(),null,SQLiteDatabase.OPEN_READWRITE|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
                        db.setForeignKeyConstraintsEnabled(true);db.beginTransaction();
                        try{RestoreRequestGuard.create(db);db.setVersion(SCHEMA);db.setTransactionSuccessful();}
                        finally{db.endTransaction();}
                    }
                    Stamp upgraded=inspect(raw,expectedSchema(store),limited(raw,MAX),SCHEMA);
                    if(upgraded.revision()!=stamp.revision()||upgraded.epoch()!=stamp.epoch())throw new IOException("Backup migration changed stamp");
                }
                // Original package stamp; temporary migrated copy has different bytes.
                keep=true;return new Verified(stamp,raw);
            }finally{if(!keep)Files.deleteIfExists(raw);}
        }
    }
    Stamp verify(TypedFixtureStore store)throws IOException{
        try(var staged=stageVerified(store)){return staged.stamp();}
    }
    void cleanup()throws IOException{
        synchronized(RegistryState.class){Files.deleteIfExists(root.resolve(NAME));}
    }
}
