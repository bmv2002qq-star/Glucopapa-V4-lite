package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Unwired V2 backup replacement. No package provider, Activity or ordinary build calls it. */
final class WorkingCorrectionRestore {
    private record Stamp(long epoch,long facts,long corrections) {}
    record Applied(long epoch,long facts,long corrections,String protectedOriginal) {}
    private static final List<String> GATES=List.of("core_correction_event_no_delete","core_correction_receipt_no_delete",
        "core_correction_base_match","core_correction_receipt_match",
        "core_fact_no_delete","core_fact_check_insert","core_fact_advance_revision");
    private record Table(String name,String order,String[] fields) {}
    private static final List<Table> TABLES=List.of(
        new Table("core_fact","revision","profile_id fact_id owner kind request_id request_digest epoch revision occurred_at_utc confirmed_at_utc meal_fact_id payload".split(" ")),
        new Table("core_correction_event","sequence","profile_id fact_id fact_version epoch sequence owner kind state occurred_at_utc confirmed_at_utc payload".split(" ")),
        new Table("core_correction_receipt","fact_id,fact_version","profile_id epoch actor request_id fact_id fact_version digest".split(" ")));
    private final SQLiteDatabase db;
    private final WorkingCorrectionArchive archive;
    private final Path recovery;
    private final Supplier<String> owner;
    private final LongSupplier elapsed;
    private static final Object REPLACE_LOCK=new Object();

    static final class Review implements AutoCloseable {
        private final WorkingCorrectionRestore origin;
        private final String profile;
        private final long start;
        private final Stamp current;
        private final boolean emptyOnly;
        private final WorkingOwnerState firstOwner;
        private final BooleanSupplier firstPairCurrent;
        private final WorkingCorrectionArchive.Review saved;
        private byte[] exact;
        private Review(WorkingCorrectionRestore origin,String profile,long start,Stamp current,WorkingCorrectionArchive.Review saved,
                       byte[] exact,boolean emptyOnly,WorkingOwnerState firstOwner,BooleanSupplier firstPairCurrent){
            this.origin=origin;this.profile=profile;this.start=start;this.current=current;this.saved=saved;this.exact=exact;
            this.emptyOnly=emptyOnly;this.firstOwner=firstOwner;this.firstPairCurrent=firstPairCurrent;
        }
        private void requireActive(WorkingCorrectionRestore claimant,long now)throws IOException {
            if(origin!=claimant || now<start || now-start>=120_000)throw new IOException("Closed or expired review");
        }
        private synchronized byte[] take(WorkingCorrectionRestore claimant,long now)throws IOException{
            requireActive(claimant,now);
            if(exact==null)throw new IOException("Closed or expired review");
            var result=exact;exact=null;return result;
        }
        private void requireFirstPair()throws IOException {
            if(firstOwner==null)return;
            try{
                if(firstPairCurrent.getAsBoolean())return;
            }catch(RuntimeException e){throw new IOException("Restore companion pair changed",e);}
            throw new IOException("Restore companion pair changed");
        }
        long currentFacts(){return current.facts();}
        long incomingFacts(){return saved.facts();}
        long incomingCorrections(){return saved.corrections();}
        @Override public synchronized void close(){if(exact!=null){Arrays.fill(exact,(byte)0);exact=null;}}
    }

    WorkingCorrectionRestore(Context c,SQLiteDatabase db,Supplier<String> owner,LongSupplier elapsed)throws IOException{
        this.db=Objects.requireNonNull(db);this.owner=Objects.requireNonNull(owner);this.elapsed=Objects.requireNonNull(elapsed);
        archive=new WorkingCorrectionArchive(c);
        recovery=Files.createDirectories(c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2"));
    }

    Review prepare(byte[] packed,String profile,char[] phrase)throws IOException {
        return prepare(packed,profile,phrase,false,null,null);
    }

    /** Trial only. This ticket cannot replace a journal or be reused after a prior restore. */
    Review prepareEmpty(byte[] packed,String profile,char[] phrase)throws IOException {
        return prepare(packed,profile,phrase,true,null,null);
    }

    /** Prerequisite for an owner-facing flow. The ticket can never fall back to replacement. */
    Review prepareForFirstOwner(byte[] packed,WorkingOwnerState owner,char[] phrase,BooleanSupplier firstPairCurrent)throws IOException {
        if(owner==null||!owner.firstRestoreAccessUnused())throw new IOException("Owner has granted module access");
        if(firstPairCurrent==null)throw new IOException("Restore companion pair required");
        return prepare(packed,WorkingOwnerState.PROFILE,phrase,true,owner,firstPairCurrent);
    }

    private Review prepare(byte[] packed,String profile,char[] phrase,boolean emptyOnly,WorkingOwnerState firstOwner,BooleanSupplier firstPairCurrent)throws IOException {
        if(packed==null || packed.length>WorkingBackupEnvelope.MAX_PACKED || !owned(profile))throw new IOException("Unowned archive");
        var exact=packed.clone();boolean keep=false;
        try{
            var stamp=stableStamp(profile,emptyOnly);
            var saved=archive.review(db,exact,profile,phrase);
            if(emptyOnly&&saved.facts()==0)throw new IOException("No archived facts to recover");
            if(!owned(profile) || !stamp.equals(stableStamp(profile,emptyOnly)))throw new IOException("Stale review");
            if(firstOwner!=null&&!firstOwner.firstRestoreAccessUnused())throw new IOException("Owner has granted module access");
            var review=new Review(this,profile,elapsed.getAsLong(),stamp,saved,exact,emptyOnly,firstOwner,firstPairCurrent);
            review.requireFirstPair();
            keep=true;return review;
        }finally{if(!keep)Arrays.fill(exact,(byte)0);}
    }

    /** This internal method assumes an explicit native confirmation, which is not wired in WORK. */
    Applied confirmed(Review review,char[] phrase)throws IOException {
        if(review==null)throw new IOException("Preview required");
        byte[] bytes=review.take(this,elapsed.getAsLong());
        try{
            synchronized(REPLACE_LOCK) {
                var firstOwner=review.firstOwner;
                if(firstOwner!=null&&!firstOwner.firstRestoreAccessUnused())throw new IOException("Owner has granted module access");
                if(!owned(review.profile)||!review.current.equals(stableStamp(review.profile,review.emptyOnly)))throw new IOException("Stale review");
                // Check password and source digest/schema before any side effect, again after persisting the original.
                if(!review.saved.equals(archive.review(db,bytes,review.profile,phrase)))throw new IOException("Source changed");
                long maximum=Math.max(review.current.epoch(),review.saved.epoch());
                if(maximum>=CoreFactLedger.MAX_SAFE)throw new IOException("Epoch limit");
                review.requireActive(this,elapsed.getAsLong());
                review.requireFirstPair();
                var original=protect(review,phrase);
                long newEpoch=maximum+1;
                return archive.withVerified(db,bytes,review.profile,phrase,(source,verified)->{
                    if(!review.saved.equals(verified))throw new IOException("Source changed");
                    review.requireActive(this,elapsed.getAsLong());
                    if(firstOwner==null)replace(source,review,newEpoch);
                    else firstOwner.withFirstRestoreWrite(()->replace(source,review,newEpoch));
                    return new Applied(newEpoch,verified.facts(),verified.corrections(),original.getFileName().toString());
                });
            }
        }finally{Arrays.fill(bytes,(byte)0);}
    }

    private Path protect(Review review,char[] password)throws IOException {
        byte[] encrypted=archive.create(db,review.profile,password);
        try{
            var a=archive.review(db,encrypted,review.profile,password);
            if(!review.current.equals(new Stamp(a.epoch(),a.facts(),a.corrections())))
                throw new IOException("Live journal changed");
            return ProtectedOriginalFile.publish(recovery,encrypted);
        }finally{Arrays.fill(encrypted,(byte)0);}
    }

    private void replace(SQLiteDatabase source,Review review,long epoch)throws IOException {
        var profile=review.profile;
        try(var publication=OwnerContextRestoreFence.begin()) {
        db.beginTransaction();
        try{
            if(!owned(profile)||!review.current.equals(stamp(profile)))throw new IOException("Stale review");
            checkEmpty(review.emptyOnly,review.current);
            var definitions=new ArrayList<String>();
            for(String gate:GATES){
                try(var q=db.rawQuery("SELECT sql FROM sqlite_master WHERE type='trigger' AND name=?",new String[]{gate})){
                    if(!q.moveToFirst()||q.isNull(0)||q.getString(0).isBlank())throw new IOException("Unverified database gate");
                    definitions.add(q.getString(0));
                }
                db.execSQL("DROP TRIGGER "+gate);
            }
            // An empty-only restore does not execute DELETE, even against an empty table.
            for(int i=review.emptyOnly?-1:TABLES.size()-1;i>=0;i--) {
                int count=db.delete(TABLES.get(i).name(),"profile_id=?",new String[]{profile});
                long expected=i==0?review.current.facts():review.current.corrections();
                if(count!=expected)throw new IOException("Prior journal count changed");
            }
            for(int i=0;i<TABLES.size();i++) {
                long count=copy(source,TABLES.get(i),profile);
                if(count!=(i==0?review.saved.facts():review.saved.corrections()))
                    throw new IOException("Snapshot count changed");
            }
            var head=new ContentValues();head.put("epoch",epoch);head.put("revision",review.saved.facts());
            if(db.update("core_profile",head,"profile_id=?",new String[]{profile})!=1)
                throw new IOException("Profile changed");
            for(String ddl:definitions)db.execSQL(ddl);
            try(var q=db.rawQuery("PRAGMA foreign_key_check",null)){if(q.moveToFirst())throw new IOException("Restored links invalid");}
            if(!owned(profile))throw new IOException("Owner scope changed");
            review.requireActive(this,elapsed.getAsLong());
            // Last sampled install identity before success; PackageManager changes are not locked by SQLite.
            review.requireFirstPair();
            db.setTransactionSuccessful();
        }catch(android.database.sqlite.SQLiteException e){throw new IOException("V2 restore rolled back",e);}
        finally{db.endTransaction();}
        }
    }

    private long copy(SQLiteDatabase source,Table table,String profile)throws IOException {
        long count=0;
        try(var q=source.query(table.name(),table.fields(),"profile_id=?",new String[]{profile},null,null,table.order())){
            while(q.moveToNext()){
                var data=new ContentValues();
                for(int i=0;i<table.fields().length;i++){
                    var column=table.fields()[i];
                    switch(q.getType(i)){
                        case Cursor.FIELD_TYPE_NULL -> data.putNull(column);
                        case Cursor.FIELD_TYPE_INTEGER -> data.put(column,q.getLong(i));
                        case Cursor.FIELD_TYPE_STRING -> data.put(column,q.getString(i));
                        case Cursor.FIELD_TYPE_BLOB -> data.put(column,q.getBlob(i));
                        default -> throw new IOException("Unexpected archived column type");
                    }
                }
                db.insertOrThrow(table.name(),null,data);count++;
            }
        }
        return count;
    }
    private boolean owned(String profile){return profile!=null&&profile.equals(owner.get());}
    private void checkEmpty(boolean emptyOnly,Stamp head)throws IOException{
        if(!emptyOnly)return;
        if(head.epoch()!=0||head.facts()!=0||head.corrections()!=0)
            throw new IOException("A fresh empty journal is required");
        for(var table:TABLES){
            try(var q=db.rawQuery("SELECT 1 FROM "+table.name()+" LIMIT 1",null)){
                if(q.moveToFirst())throw new IOException("A fresh empty journal is required");
            }
        }
    }
    private Stamp stableStamp(String profile,boolean emptyOnly)throws IOException{
        if(db.getVersion()!=2 || db.inTransaction())throw new IOException("V2 restore requires its own transaction");
        db.beginTransactionNonExclusive();
        try{
            var current=stamp(profile);checkEmpty(emptyOnly,current);return current;
        }finally{db.endTransaction();}
    }
    private Stamp stamp(String profile)throws IOException{
        try(var q=db.rawQuery("SELECT profile_id,epoch,revision FROM core_profile LIMIT 2",null)){
            if(!q.moveToFirst() || !profile.equals(q.getString(0)))throw new IOException("Unowned database");
            var s=new Stamp(q.getLong(1),q.getLong(2),WorkingCorrectionPreview.correctionSequence(db,profile));
            if(q.moveToNext())throw new IOException("Multiple profiles");
            return s;
        }
    }
}
