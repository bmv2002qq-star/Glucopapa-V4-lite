package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** CORE-internal replacement. An exact, fresh preview is required, then an explicitly confirmed call.
 * The restore Activity route is restricted to the isolated validation build.
 */
final class WorkingLedgerRestore {
    private static final long LIFETIME=120_000;
    private static final Object LOCK=new Object();
    private static final List<String> TRIGGERS=List.of("core_fact_no_delete","core_fact_check_insert","core_fact_advance_revision");
    record Result(long restoredRevision,long newEpoch,String protectedOriginalName) {}

    static final class Review implements AutoCloseable {
        private final WorkingLedgerRestore owner;
        private final String profile;
        private final CoreFactLedger.Head live;
        private final WorkingLedgerBackup.Preview archived;
        private final WorkingLedgerBackup.Comparison difference;
        private final long deadline;
        private byte[] packed;
        private Review(WorkingLedgerRestore owner,String profile,CoreFactLedger.Head live,
                WorkingLedgerBackup.Preview archived,WorkingLedgerBackup.Comparison difference,long deadline,byte[] packed) {
            this.owner=owner;this.profile=profile;this.live=live;this.archived=archived;this.difference=difference;this.deadline=deadline;this.packed=packed;
        }
        WorkingLedgerBackup.Preview source() { return archived; }
        CoreFactLedger.Head current() { return live; }
        WorkingLedgerBackup.Comparison difference() { return difference; }
        private synchronized byte[] take(WorkingLedgerRestore claimant) throws IOException {
            if(owner!=claimant || packed==null || SystemClock.elapsedRealtime()>=deadline) throw new IOException("Review expired");
            var result=packed;packed=null;return result;
        }
        @Override public synchronized void close() {
            if(packed!=null) {Arrays.fill(packed,(byte)0);packed=null;}
        }
    }

    private final CoreFactLedger ledger;
    private final WorkingLedgerBackup backup;
    private final Path recoveryDir;
    WorkingLedgerRestore(Context c,CoreFactLedger stage) throws IOException {
        ledger=Objects.requireNonNull(stage);
        backup=new WorkingLedgerBackup(c,ledger);
        recoveryDir=Files.createDirectories(recoveryPath(c));
    }

    private static Path recoveryPath(Context context) {
        return context.getApplicationContext().getNoBackupFilesDir().toPath().resolve("pre-restore-ledger");
    }
    static boolean hasProtectedOriginal(Context context) {
        var directory=recoveryPath(context);
        var noLinks=java.nio.file.LinkOption.NOFOLLOW_LINKS;
        if(!Files.isDirectory(directory,noLinks))return false;
        try(var files=Files.newDirectoryStream(directory,"original-*.gp4w")){
            for(var file:files)if(Files.isRegularFile(file,noLinks))return true;
            return false;
        }catch(IOException|RuntimeException denied){return false;}
    }

    Review prepare(byte[] packed,String profile,char[] password) throws IOException {
        if(packed==null || packed.length>WorkingBackupEnvelope.MAX_PACKED) throw new IOException("Archive bound");
        byte[] stable=packed.clone();boolean retained=false;
        try {
            var start=ledger.head(profile);
            if(start==null) throw new IOException("Local owned profile required");
            var checked=backup.compare(stable,profile,password);
            if(!matches(start,ledger.head(profile))) throw new IOException("Working journal changed while reviewing");
            retained=true;return new Review(this,profile,start,checked.preview(),checked.comparison(),
                SystemClock.elapsedRealtime()+LIFETIME,stable);
        } finally { if(!retained)Arrays.fill(stable,(byte)0); }
    }

    /** Must only be called from the positive action of a native CORE review. */
    Result confirm(Review review,char[] password) throws IOException {
        if(review==null)throw new IOException("Exact review required");
        byte[] archive=review.take(this);
        synchronized(LOCK) {
            try {
                if(!matches(review.live,ledger.head(review.profile))) throw new IOException("Review is stale");
                try(var source=backup.material(archive,review.profile,password)){
                    if(!source.preview().equals(review.archived) || source.facts().size()!=review.archived.revision())
                        throw new IOException("Source changed");
                    long high=Math.max(review.live.epoch(),review.archived.epoch());
                    if(high>=CoreFactLedger.MAX_SAFE) throw new IOException("Epoch limit");
                    long epoch=high+1;
                    var path=protectOriginal(review,password);
                    var live=ledger.getWritableDatabase();
                    try(var publication=OwnerContextRestoreFence.begin()) {
                    live.beginTransaction();
                    try {
                        if(!matches(review.live,headInTransaction(live,review.profile))) throw new IOException("Review is stale");
                        var sql=triggers(live);
                        for(String name:TRIGGERS)live.execSQL("DROP TRIGGER "+name);
                        if(live.delete("core_fact","profile_id=?",new String[]{review.profile})!=review.live.revision())
                            throw new IOException("Original facts changed");
                        for(var fact:source.facts()) append(live,review.profile,fact);
                        var head=new ContentValues();head.put("epoch",epoch);head.put("revision",review.archived.revision());
                        if(live.update("core_profile",head,"profile_id=?",new String[]{review.profile})!=1)
                            throw new IOException("Profile missing");
                        for(String definition:sql)live.execSQL(definition);
                        try(var bad=live.rawQuery("PRAGMA foreign_key_check",null)) {
                            if(bad.moveToFirst())throw new IOException("Unverified restored links");
                        }
                        live.setTransactionSuccessful();
                    } catch(android.database.sqlite.SQLiteException e) { throw new IOException("Restore rolled back",e); }
                    finally {live.endTransaction();}
                    }
                    return new Result(review.archived.revision(),epoch,path.getFileName().toString());
                }
            } finally { Arrays.fill(archive,(byte)0); }
        }
    }
    /** Read the latest protected original, never accepting an external path or exposing plaintext. */
    byte[] verifiedOriginal(String profile,char[] password) throws IOException {
        synchronized(LOCK) {
            Path chosen=null;
            java.nio.file.attribute.FileTime newest=null;
            var noLinks=java.nio.file.LinkOption.NOFOLLOW_LINKS;
            try(var files=Files.newDirectoryStream(recoveryDir,"original-*.gp4w")) {
                for(var file:files) {
                    if(!Files.isRegularFile(file,noLinks))continue;
                    var modified=Files.getLastModifiedTime(file,noLinks);
                    int order=newest==null?1:modified.compareTo(newest);
                    if(chosen==null || order>0 || (order==0 && file.compareTo(chosen)>0)) {
                        chosen=file;newest=modified;
                    }
                }
            }
            if(chosen==null)throw new IOException("No protected original");
            byte[] bytes;
            try(var in=Files.newInputStream(chosen,noLinks)) {
                bytes=in.readNBytes(WorkingBackupEnvelope.MAX_PACKED+1);
            }
            boolean validated=false;
            try {
                backup.preview(bytes,profile,password);
                validated=true;return bytes;
            } finally { if(!validated)Arrays.fill(bytes,(byte)0); }
        }
    }
    private Path protectOriginal(Review review,char[] password) throws IOException {
        byte[] original=backup.create(review.profile,password);
        try {
            var meta=backup.preview(original,review.profile,password);
            if(meta.revision()!=review.live.revision() || meta.epoch()!=review.live.epoch())
                throw new IOException("Original changed before backup");
            return ProtectedOriginalFile.publish(recoveryDir,original);
        } finally {Arrays.fill(original,(byte)0);}
    }
    private static CoreFactLedger.Head headInTransaction(SQLiteDatabase db,String profile) throws IOException {
        try(var c=db.rawQuery("SELECT profile_id,epoch,revision FROM core_profile LIMIT 2",null)) {
            if(!c.moveToFirst() || !profile.equals(c.getString(0))) throw new IOException("Owner profile changed");
            var head=new CoreFactLedger.Head(c.getLong(1),c.getLong(2));
            if(c.moveToNext())throw new IOException("Multiple profiles");
            return head;
        }
    }
    private static boolean matches(CoreFactLedger.Head a,CoreFactLedger.Head b) {
        return a!=null && b!=null && a.epoch()==b.epoch() && a.revision()==b.revision();
    }
    private static List<String> triggers(SQLiteDatabase db) throws IOException {
        var exact=new ArrayList<String>();
        for(String name:TRIGGERS) {
            try(var c=db.rawQuery("SELECT sql FROM sqlite_master WHERE type='trigger' AND tbl_name='core_fact' AND name=?",new String[]{name})) {
                if(!c.moveToFirst() || c.isNull(0)) throw new IOException("Missing immutable journal guard");
                exact.add(c.getString(0));
            }
        }
        return exact;
    }
    private static void append(SQLiteDatabase db,String owner,WorkingLedgerBackup.ArchivedFact fact) {
        var v=new ContentValues();
        v.put("profile_id",owner);v.put("fact_id",fact.id());v.put("owner",fact.owner());v.put("kind",fact.kind());
        v.put("request_id",fact.request());v.put("request_digest",fact.digest());v.put("epoch",fact.epoch());
        v.put("revision",fact.revision());v.put("occurred_at_utc",fact.occurred());v.put("confirmed_at_utc",fact.confirmed());
        if(fact.linked()==null)v.putNull("meal_fact_id");else v.put("meal_fact_id",fact.linked());
        v.put("payload",fact.payload());db.insertOrThrow("core_fact",null,v);
    }
}
