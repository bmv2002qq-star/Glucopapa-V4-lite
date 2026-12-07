package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Export/preview only. A verified archive is not permission to restore or mutate a working ledger. */
final class WorkingLedgerBackup {
    record Preview(long epoch,long revision,long meals,long injections,Instant oldest,Instant latest) {}
    record ArchivedFact(String id,String owner,String kind,String request,String digest,long epoch,long revision,
                        String occurred,String confirmed,String linked,byte[] payload) {}
    record Material(Preview preview,List<ArchivedFact> facts) { Material { facts=List.copyOf(facts); } }
    private final Path privateDir;
    private final CoreFactLedger ledger;
    WorkingLedgerBackup(Context c,CoreFactLedger ledger) throws IOException {
        privateDir=WorkingBackupStage.ensure(c.getApplicationContext().getCacheDir().toPath());
        this.ledger=Objects.requireNonNull(ledger);
    }

    byte[] create(String owner,char[] passphrase) throws IOException {
        synchronized(WorkingBackupStage.LOCK) {
            WorkingBackupStage.discardAbandoned(privateDir);
            return createExclusive(owner,passphrase);
        }
    }

    private byte[] createExclusive(String owner,char[] passphrase) throws IOException {
        checkedProfile(owner);
        var live=ledger.getWritableDatabase();
        if(ledger.head(owner)==null) throw new IOException("No owned journal");
        if(pragmaNumber(live,"page_count")*pragmaNumber(live,"page_size")>WorkingBackupEnvelope.MAX_PLAIN)
            throw new IOException("Ledger exceeds current export bound");
        Path raw=Files.createTempFile(privateDir,"copy-",".sqlite");
        try {
            Files.delete(raw);
            var expected=schema(live);
            live.execSQL("VACUUM INTO ?",new Object[]{raw.toString()});
            byte[] bytes;
            try(var in=Files.newInputStream(raw)) { bytes=in.readNBytes(WorkingBackupEnvelope.MAX_PLAIN+1); }
            try {
                if(bytes.length==0 || bytes.length>WorkingBackupEnvelope.MAX_PLAIN) throw new IOException("Copy size");
                inspect(raw,owner,expected,null);
                return WorkingBackupEnvelope.pack(bytes,passphrase);
            } finally { Arrays.fill(bytes,(byte)0); }
        } catch(android.database.sqlite.SQLiteException e) { throw new IOException("Could not create validated journal snapshot",e); }
        finally { cleanup(raw); }
    }

    Preview preview(byte[] packed,String owner,char[] passphrase) throws IOException {
        return load(packed,owner,passphrase,null);
    }

    Material material(byte[] packed,String owner,char[] phrase) throws IOException {
        var collected=new ArrayList<ArchivedFact>();
        Preview p=load(packed,owner,phrase,collected);
        return new Material(p,collected);
    }

    private Preview load(byte[] packed,String owner,char[] passphrase,List<ArchivedFact> collected) throws IOException {
        synchronized(WorkingBackupStage.LOCK) {
            WorkingBackupStage.discardAbandoned(privateDir);
            return loadExclusive(packed,owner,passphrase,collected);
        }
    }

    private Preview loadExclusive(byte[] packed,String owner,char[] passphrase,List<ArchivedFact> collected) throws IOException {
        checkedProfile(owner);
        byte[] data=WorkingBackupEnvelope.unpack(packed,passphrase);
        Path raw=null;
        try {
            raw=Files.createTempFile(privateDir,"preview-",".sqlite");
            Files.write(raw,data);
            return inspect(raw,owner,schema(ledger.getReadableDatabase()),collected);
        } finally {
            Arrays.fill(data,(byte)0);
            if(raw!=null) cleanup(raw);
        }
    }

    private static Preview inspect(Path file,String owner,List<String> expect,List<ArchivedFact> collected) throws IOException {
        try(var db=SQLiteDatabase.openDatabase(file.toString(),null,
                SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
            if(db.getVersion()!=1 || !schema(db).equals(expect)) throw new IOException("Unsupported journal schema");
            try(var c=db.rawQuery("PRAGMA quick_check(1)",null)) {
                if(!c.moveToFirst() || !"ok".equals(c.getString(0)) || c.moveToNext()) throw new IOException("Journal integrity");
            }
            try(var c=db.rawQuery("PRAGMA foreign_key_check",null)) {
                if(c.moveToFirst()) throw new IOException("Invalid journal links");
            }
            long epoch,revision;
            try(var c=db.rawQuery("SELECT profile_id,epoch,revision FROM core_profile LIMIT 2",null)) {
                if(!c.moveToFirst() || !owner.equals(c.getString(0))) throw new IOException("Wrong journal profile");
                epoch=c.getLong(1);revision=c.getLong(2);
                if(c.moveToNext() || epoch<0 || epoch>CoreFactLedger.MAX_SAFE || revision<0 || revision>CoreFactLedger.MAX_SAFE)
                    throw new IOException("Ambiguous journal scope");
            }
            long total=0,meals=0,injections=0;
            Instant oldest=null,latest=null;
            try(var c=db.rawQuery("SELECT f.owner,f.epoch,f.request_id,f.revision,f.kind,f.occurred_at_utc,f.confirmed_at_utc,f.meal_fact_id,f.payload,f.request_digest,m.kind,f.fact_id,m.revision"
                +" FROM core_fact f LEFT JOIN core_fact m ON m.profile_id=f.profile_id AND m.fact_id=f.meal_fact_id"
                +" WHERE f.profile_id=? ORDER BY f.revision",new String[]{owner})) {
                while(c.moveToNext()) {
                    String role=c.getString(0),request=c.getString(2),link=c.getString(7), id=c.getString(11);
                    if(id==null || !id.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}") ||
                       c.getLong(1)>epoch || c.getLong(3)!=++total || (link!=null && (!"MEAL".equals(c.getString(10)) || c.getLong(12)>=total)))
                        throw new IOException("Invalid fact revision or link");
                    var kind=CoreFactLedger.Kind.valueOf(c.getString(4));
                    byte[] raw=c.getBlob(8);
                    var payload=WorkingFactPayload.decode(raw);
                    if(kind==CoreFactLedger.Kind.MEAL) {
                        if(!(payload instanceof WorkingFactPayload.MealFact) || link!=null) throw new IOException("Invalid meal");
                        meals++;
                    } else {
                        if(!(payload instanceof WorkingFactPayload.InjectionFact i) || !Objects.equals(i.injection().mealFactId(),link))
                            throw new IOException("Invalid injection");
                        injections++;
                    }
                    var occurred=Instant.parse(c.getString(5));
                    var cmd=new CoreFactLedger.Command(new CoreFactLedger.Scope(owner,role,c.getLong(1),request),kind,
                        occurred,Instant.parse(c.getString(6)),link,raw);
                    if(oldest==null || occurred.isBefore(oldest))oldest=occurred;
                    if(latest==null || occurred.isAfter(latest))latest=occurred;
                    String receipt=c.getString(9);
                    if(!CoreFactLedger.digest(cmd).equals(receipt)) throw new IOException("Receipt digest mismatch");
                    if(collected!=null) collected.add(new ArchivedFact(id,role,kind.name(),request,receipt,c.getLong(1),
                        total,c.getString(5),c.getString(6),link,raw));
                }
            }
            if(total!=revision) throw new IOException("Incomplete journal revision");
            return new Preview(epoch,revision,meals,injections,oldest,latest);
        } catch(android.database.sqlite.SQLiteException | IllegalArgumentException | java.time.DateTimeException e) {
            throw new IOException("Invalid journal snapshot",e);
        }
    }
    private static List<String> schema(SQLiteDatabase db) {
        var result=new ArrayList<String>();
        try(var c=db.rawQuery("SELECT type,name,tbl_name,sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name!='android_metadata' ORDER BY type,name",null)) {
            while(c.moveToNext()) for(int i=0;i<4;i++) result.add(c.isNull(i)?"":c.getString(i));
        }
        return List.copyOf(result);
    }
    private static long pragmaNumber(SQLiteDatabase db,String pragma) throws IOException {
        try(var c=db.rawQuery("PRAGMA "+pragma,null)) {
            if(!c.moveToFirst()) throw new IOException("Unavailable SQLite bounds");
            long n=c.getLong(0);
            if(n<1 || n>Integer.MAX_VALUE) throw new IOException("SQLite bounds");
            return n;
        }
    }
    private static void checkedProfile(String owner) { new CoreFactLedger.Scope(owner,"M02",0,"scope"); }
    private static void cleanup(Path file) throws IOException {
        Files.deleteIfExists(file);
        for(String suffix:List.of("-journal","-wal","-shm")) Files.deleteIfExists(Path.of(file+suffix));
    }
}
