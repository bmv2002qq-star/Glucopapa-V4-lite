package org.glukopapa.v4.lite.qa.receipt;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class ReceiptInstrument extends Instrumentation {
    private static final String APP = "org.glukopapa.v4.lite.qa.receipt";
    private static final String TAG = "V4ReceiptFixture";
    private static final byte[] ORIGINAL = "opaque-test-original".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] OTHER = "unrelated-test-file".getBytes(StandardCharsets.US_ASCII);
    private static final String NAME = "original-for-operation.gp4w";
    private String phase;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase=args==null ? "" : args.getString("phase","");
        start();
    }

    private static void want(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }

    private static SQLiteDatabase open(Path file) {
        var db=SQLiteDatabase.openOrCreateDatabase(file.toFile(),null);
        want(db.enableWriteAheadLogging(),"WAL not enabled");
        db.execSQL("PRAGMA synchronous=FULL");
        return db;
    }

    private static long number(SQLiteDatabase db,String sql) {
        try (var c=db.rawQuery(sql,null)) {
            want(c.moveToFirst(),"Missing integer query result");
            return c.getLong(0);
        }
    }

    private static String digest(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static void publish(Path file,byte[] value) throws Exception {
        try(var out=new java.io.FileOutputStream(file.toFile())) {
            out.write(value);
            out.getFD().sync();
        }
        want(Files.isDirectory(file.getParent(),java.nio.file.LinkOption.NOFOLLOW_LINKS),"Isolated original parent");
        var parent=android.system.Os.open(file.getParent().toString(),android.system.OsConstants.O_RDONLY,0);
        try { android.system.Os.fsync(parent); } finally { android.system.Os.close(parent); }
    }

    private static void portableSchema(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE head(epoch INTEGER NOT NULL,revision INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE fact(id TEXT PRIMARY KEY)");
    }

    private static void seed(SQLiteDatabase db) {
        portableSchema(db);
        db.execSQL("CREATE TABLE receipt(epoch INTEGER PRIMARY KEY, original TEXT NOT NULL, sha TEXT NOT NULL)");
        db.execSQL("INSERT INTO head VALUES(0,1)");
        db.execSQL("INSERT INTO fact VALUES('prior')");
    }

    private static boolean originalMatches(SQLiteDatabase db,Path dir) throws Exception {
        try(var c=db.rawQuery("SELECT original,sha FROM receipt JOIN head ON receipt.epoch=head.epoch",null)) {
            if(!c.moveToFirst()) return false;
            String name=c.getString(0);
            want(name.equals(NAME) && !c.isNull(1),"Receipt original name");
            Path p=dir.resolve(name);
            return Files.isRegularFile(p,java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    && digest(Files.readAllBytes(p)).equals(c.getString(1));
        }
    }

    private static void stopWithoutReply(String phase) {
        Log.i(TAG,phase);
        Process.killProcess(Process.myPid());
        throw new IllegalStateException("Killing fixture process returned unexpectedly");
    }

    @Override public void onStart() {
        var result=new Bundle();
        try {
            var context=getTargetContext();
            want(APP.equals(context.getPackageName()) && "ranchu".equals(Build.HARDWARE)
                    && Build.VERSION.SDK_INT==36,"Isolated API36 emulator only");
            Path dir=context.getFilesDir().toPath(), file=dir.resolve("fixture.sqlite");
            try(var db=open(file)) {
                switch(phase) {
                    case "seed" -> seed(db);
                    case "before", "after" -> {
                        publish(dir.resolve(NAME),ORIGINAL);
                        db.beginTransaction();
                        db.execSQL("DELETE FROM fact");
                        db.execSQL("INSERT INTO fact VALUES('restored')");
                        db.execSQL("UPDATE head SET epoch=1, revision=1");
                        db.execSQL("INSERT INTO receipt VALUES(1,?,?)", new Object[]{NAME,digest(ORIGINAL)});
                        if(phase.equals("before")) stopWithoutReply("BEFORE_COMMIT");
                        db.setTransactionSuccessful();
                        db.endTransaction();
                        stopWithoutReply("AFTER_COMMIT");
                    }
                    case "verify-before" -> {
                        want(number(db,"SELECT epoch FROM head")==0 && number(db,"SELECT COUNT(*) FROM fact WHERE id='prior'")==1
                                && number(db,"SELECT COUNT(*) FROM receipt")==0 && !originalMatches(db,dir)
                                && Files.isRegularFile(dir.resolve(NAME)),"Precommit state and orphan");
                    }
                    case "verify-after" -> {
                        want(number(db,"SELECT epoch FROM head")==1 && number(db,"SELECT COUNT(*) FROM fact WHERE id='restored'")==1,
                                "Committed record and epoch");
                        publish(dir.resolve("another-newer-file.gp4w"),OTHER);
                        db.execSQL("UPDATE head SET revision=2");
                        want(originalMatches(db,dir),"Receipt exact file after newer orphan and revision");
                        try(var portable=open(dir.resolve("portable-fixture.sqlite"))) {
                            portableSchema(portable);
                            portable.execSQL("INSERT INTO head VALUES(1,2)");
                            portable.execSQL("INSERT INTO fact VALUES('restored')");
                            want(number(portable,"SELECT COUNT(*) FROM sqlite_master WHERE name='receipt'")==0
                                    && number(portable,"SELECT COUNT(*) FROM fact")==1,"Receipt absent from portable projection");
                        }
                        publish(dir.resolve(NAME),OTHER);
                        publish(dir.resolve("orphan-with-matching-digest.gp4w"),ORIGINAL);
                        want(!originalMatches(db,dir) && number(db,"SELECT revision FROM head")==2
                                && number(db,"SELECT COUNT(*) FROM fact")==1,"Tamper must not fall back or write");
                    }
                    default -> throw new IllegalArgumentException("Unknown phase");
                }
            }
            result.putString("result","PASS");
            result.putString("phase",phase);
            finish(Activity.RESULT_OK,result);
        } catch(Exception ex) {
            result.putString("phase",phase + ": " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
