package org.glukopapa.v4.lite.g0.core;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.HexFormat;

/** Debug-only transaction proof. No exported entry point, no clinical data, no restore implementation. */
final class G0Store extends SQLiteOpenHelper {
    static final String DB = "g0_store_synthetic.db";
    record Scope(String profile, String owner) {
        Scope {
            if (!("synthetic-p1".equals(profile) || "synthetic-p2".equals(profile)) ||
                !("synthetic-a".equals(owner) || "synthetic-b".equals(owner)))
                throw new IllegalArgumentException("Synthetic scope only");
        }
    }
    record Op(String id, long expected, String payload) {}
    record Receipt(long revision, long epoch, String digest) {}
    enum Fault { NONE, AFTER_FACT, AFTER_RECEIPT }
    static final class Conflict extends RuntimeException {}
    static final class Unknown extends RuntimeException {}
    static final class Injected extends RuntimeException {}
    private static final long MAX = 9007199254740991L;
    G0Store(Context c) { super(c, DB, null, 1); }
    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE state(id INTEGER PRIMARY KEY CHECK(id=1), revision INTEGER NOT NULL, epoch INTEGER NOT NULL)");
        db.execSQL("INSERT INTO state VALUES(1,0,0)");
        db.execSQL("CREATE TABLE fact(profile TEXT NOT NULL,id TEXT NOT NULL,owner TEXT NOT NULL,version INTEGER NOT NULL CHECK(version>0),payload TEXT NOT NULL,PRIMARY KEY(profile,id))");
        db.execSQL("CREATE TABLE changes(revision INTEGER NOT NULL,ordinal INTEGER NOT NULL,profile TEXT NOT NULL,id TEXT NOT NULL,version INTEGER NOT NULL,payload TEXT NOT NULL,PRIMARY KEY(revision,ordinal),FOREIGN KEY(profile,id) REFERENCES fact(profile,id))");
        db.execSQL("CREATE TABLE receipt(epoch INTEGER NOT NULL,profile TEXT NOT NULL,owner TEXT NOT NULL,request TEXT NOT NULL,digest TEXT NOT NULL,revision INTEGER NOT NULL,PRIMARY KEY(epoch,profile,owner,request))");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next) { throw new IllegalStateException("No migration"); }
    private static long[] state(SQLiteDatabase db) {
        try(Cursor c=db.rawQuery("SELECT revision,epoch FROM state WHERE id=1",null)) {
            if(!c.moveToFirst()) throw new IllegalStateException("Missing state");
            return new long[]{c.getLong(0),c.getLong(1)};
        }
    }
    private static boolean id(String x) { return x!=null && x.matches("[A-Za-z0-9_-]{1,80}"); }
    private static String digest(List<Op> ops) {
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(DataOutputStream out=new DataOutputStream(bytes)) {
                out.writeInt(ops.size());
                for(Op op:ops) {
                    for(String x:new String[]{op.id(),op.payload()}) {
                        byte[] b=x.getBytes(StandardCharsets.UTF_8);
                        out.writeInt(b.length); out.write(b);
                    }
                    out.writeLong(op.expected());
                }
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch(Exception e) { throw new IllegalStateException(e); }
    }
    private static Receipt lookup(SQLiteDatabase db,Scope s,String request,long epoch) {
        try(Cursor c=db.rawQuery("SELECT revision,digest FROM receipt WHERE epoch=? AND profile=? AND owner=? AND request=?",
                new String[]{Long.toString(epoch),s.profile(),s.owner(),request})) {
            return c.moveToFirst()?new Receipt(c.getLong(0),epoch,c.getString(1)):null;
        }
    }
    Receipt lookup(Scope s,String request,long epoch) {
        SQLiteDatabase db=getReadableDatabase();
        db.beginTransaction();
        try {
            if(state(db)[1]!=epoch) throw new Unknown();
            Receipt r=lookup(db,s,request,epoch);
            db.setTransactionSuccessful();
            return r;
        } finally { db.endTransaction(); }
    }
    Receipt write(Scope s,String request,long epoch,List<Op> ops,Fault fault) {
        if(s==null || !id(request) || epoch<0 || fault==null || ops==null || ops.isEmpty() || ops.size()>500)
            throw new IllegalArgumentException("Bad request");
        ops=List.copyOf(ops);
        HashSet<String> seen=new HashSet<>();
        for(Op op:ops) {
            if(!id(op.id()) || !seen.add(op.id()) || op.expected()<0 || op.expected()>=MAX ||
               op.payload()==null || !op.payload().matches("synthetic:[A-Za-z0-9_-]{1,80}"))
                throw new IllegalArgumentException("Bad synthetic operation");
        }
        String digest=digest(ops);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransaction();
        try {
            long[] current=state(db);
            if(current[1]!=epoch) throw new Unknown();
            Receipt prior=lookup(db,s,request,epoch);
            if(prior!=null) {
                if(!prior.digest().equals(digest)) throw new Conflict();
                db.setTransactionSuccessful(); return prior;
            }
            if(current[0]>=MAX) throw new IllegalStateException("Revision exhausted");
            long revision=current[0]+1;
            int ordinal=0;
            for(Op op:ops) {
                long version=0;
                try(Cursor row=db.rawQuery("SELECT owner,version FROM fact WHERE profile=? AND id=?",new String[]{s.profile(),op.id()})) {
                    if(row.moveToFirst()) {
                        if(!s.owner().equals(row.getString(0))) throw new SecurityException("Owner mismatch");
                        version=row.getLong(1);
                    }
                }
                if(version!=op.expected()) throw new Conflict();
                if(version==0) db.execSQL("INSERT INTO fact VALUES(?,?,?,?,?)",new Object[]{s.profile(),op.id(),s.owner(),1,op.payload()});
                else db.execSQL("UPDATE fact SET version=?,payload=? WHERE profile=? AND id=?",new Object[]{version+1,op.payload(),s.profile(),op.id()});
                db.execSQL("INSERT INTO changes VALUES(?,?,?,?,?,?)",new Object[]{revision,ordinal++,s.profile(),op.id(),version+1,op.payload()});
                if(fault==Fault.AFTER_FACT) throw new Injected();
            }
            db.execSQL("UPDATE state SET revision=? WHERE id=1",new Object[]{revision});
            db.execSQL("INSERT INTO receipt VALUES(?,?,?,?,?,?)",new Object[]{epoch,s.profile(),s.owner(),request,digest,revision});
            if(fault==Fault.AFTER_RECEIPT) throw new Injected();
            db.setTransactionSuccessful();
            return new Receipt(revision,epoch,digest);
        } finally { db.endTransaction(); }
    }
}
