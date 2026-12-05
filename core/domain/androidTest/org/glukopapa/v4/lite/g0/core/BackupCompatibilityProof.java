package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;

/** Reconstruct actual v4 storage and historical private package format before migrating. */
final class BackupCompatibilityProof {
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static byte[] hash(byte[] bytes)throws Exception{return MessageDigest.getInstance("SHA-256").digest(bytes);}
    static String schema(SQLiteDatabase db)throws Exception{
        var b=new StringBuilder();
        try(var c=db.rawQuery("SELECT type,name,tbl_name,sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name!='android_metadata' ORDER BY type,name",null)){
            while(c.moveToNext())for(int i=0;i<4;i++){String s=c.getString(i);b.append(s==null?"-1:":s.length()+":"+s);}
        }
        return HexFormat.of().formatHex(hash(b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    static byte[] pack(byte[] raw,String schema,long revision,long epoch,int version)throws Exception{
        var buffer=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(buffer)){
            out.writeInt(0x47503442);out.writeInt(1);out.writeInt(version);out.writeUTF(schema);
            out.writeLong(revision);out.writeLong(epoch);out.writeInt(raw.length);out.write(hash(raw));out.write(raw);
        }return buffer.toByteArray();
    }
    static String run(Context c)throws Exception{
        var backup=new FixtureBackup(c);backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);
        var root=c.getNoBackupFilesDir().toPath().resolve("g0-private-backups");
        var raw=root.resolve("legacy-fixture.db");var file=root.resolve("g0-snapshot.gpb");
        String p=TypedFixtureProof.P;var t=TypedFixtureProof.T;
        byte[] original,bytes;String schema;FactService.Committed committed;
        try{
            try(var store=new TypedFixtureStore(c)){
                var svc=new FactService(store);
                committed=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,p),TypedFixtureProof.meal(p));
                new SettingsFixtureStore(store).commit(p,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),t,t,SettingsFixtureStore.Fault.NONE);
                var db=store.getWritableDatabase();
                db.execSQL("DROP TABLE restore_request_guard");db.setVersion(4);
                schema=schema(db);
                Files.deleteIfExists(raw);
                db.execSQL("VACUUM INTO ?",new Object[]{raw.toString()});
                bytes=Files.readAllBytes(raw);
                original=pack(bytes,schema,2,0,4);Files.write(file,original);
            }
            try(var store=new TypedFixtureStore(c)){
                var db=store.getWritableDatabase();var svc=new FactService(store);
                check(db.getVersion()==5&&TypedFixtureProof.count(store,"restore_request_guard")==0,"Live v4 migration");
                check(svc.lookup(TypedFixtureProof.caller(Module.M02,p),new FactService.Lookup("synthetic-meal",p,0)).equals(committed),"Live receipt preserved");
                check(new SettingsFixtureStore(store).snapshot(p,0).effective().version()==1,"Live settings preserved");
                var stamp=backup.verify(store);
                check(stamp.revision()==2&&stamp.epoch()==0&&stamp.sha256().equals(HexFormat.of().formatHex(hash(bytes))),"Legacy header and hash");
                check(Arrays.equals(original,Files.readAllBytes(file)),"Legacy bytes not mutated");
                Files.write(file,pack(bytes,schema,2,0,3));
                try{backup.verify(store);throw new AssertionError("Unsupported schema accepted");}catch(IOException expected){}
                Files.write(file,pack(bytes,"0".repeat(64),2,0,4));
                try{backup.verify(store);throw new AssertionError("Wrong schema accepted");}catch(IOException expected){}
                Files.write(file,original);
                new SettingsFixtureStore(store).commit(p,0,1,new SettingsFixtureStore.Values("Europe/London",null,null,null),t.plusSeconds(1),t.plusSeconds(1),SettingsFixtureStore.Fault.NONE);
                check(FixtureRestore.restore(store,backup,stamp,3,0,FixtureRestore.Fault.NONE).equals(new FixtureRestore.Stamp(4,1)),"Legacy restored");
                check(new CorrectionFixtureStore(store).current(p,1).facts().get(0).id().equals(committed.receipt().factId()),"Restored fact");
                check(new SettingsFixtureStore(store).snapshot(p,1).effective().values().zone().equals("UTC"),"Restored settings");
                TypedFixtureProof.err(svc.lookup(TypedFixtureProof.caller(Module.M02,p),new FactService.Lookup("synthetic-meal",p,1)),FactService.Code.UNKNOWN_OUTCOME);
                check(Arrays.equals(original,Files.readAllBytes(file)),"Legacy package unchanged after restore");
                check(backup.create(store).epoch()==1&&backup.verify(store).epoch()==1,"New v5 backup");
            }
            return "v4 live migration; v4 private package; unsupported and wrong schema denied; restore; source unchanged; v5 backup";
        }finally{Files.deleteIfExists(raw);backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);}
    }
}
