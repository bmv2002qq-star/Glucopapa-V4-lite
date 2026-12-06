package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.glukopapa.v4.lite.working.CoreFactLedger.*;

public final class LedgerInstrument extends Instrumentation {
    private static final Instant WHEN = Instant.parse("2026-01-01T00:00:00Z");
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    private static Command meal(String profile, String request, int value) {
        return new Command(new Scope(profile,"M02",0,request),Kind.MEAL,WHEN,WHEN,null,new byte[]{(byte)value});
    }
    private static void require(boolean yes, String error) {
        if (!yes) throw new AssertionError(error);
    }

    @Override public void onStart() {
        var context = getTargetContext();
        var output = new Bundle();
        try {
            require(context.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"Not an isolated probe");
            context.deleteDatabase(DB);
            var original = meal("p","r",1);
            Receipt first;
            try (var db = new CoreFactLedger(context)) {
                require(db.head("p") == null && db.append(original).status() == Status.PROFILE_ABSENT,"Inactive profile");
                require(db.initializeProfile("p") && db.initializeProfile("q") && !db.initializeProfile("p"),"Explicit setup");
                first = db.append(original);
                require(first.status() == Status.COMMITTED && first.revision() == 1,"Initial commit");
                require(db.append(original).equals(first),"Idempotent replay");
                require(db.append(meal("p","r",2)).status() == Status.CONFLICT,"Digest conflict");
                require(db.lookup(new Scope("q","M02",0,"r")).status() == Status.NOT_FOUND,"Profile fence");
                require(db.lookup(new Scope("p","M03",0,"r")).status() == Status.NOT_FOUND,"Owner fence");
                require(db.lookup(new Scope("p","M02",1,"r")).status() == Status.STALE_EPOCH,"Epoch fence");
                var foreignLink = new Command(new Scope("q","M03",0,"shot"),Kind.INJECTION,WHEN,WHEN,first.factId(),new byte[]{1});
                require(db.append(foreignLink).status() == Status.INVALID_MEAL_LINK,"Foreign meal link");
                var ownLink = new Command(new Scope("p","M03",0,"shot"),Kind.INJECTION,WHEN,WHEN,first.factId(),new byte[]{1});
                require(db.append(ownLink).revision() == 2,"In-profile meal link");
                db.getWritableDatabase().execSQL("CREATE TRIGGER invoke_failure AFTER UPDATE OF revision ON core_profile " +
                    "WHEN NEW.profile_id='p' AND NEW.revision=3 BEGIN SELECT RAISE(ABORT,'test abort'); END");
                boolean aborted = false;
                try { db.append(meal("p","fail",3)); } catch (SQLiteException e) { aborted = true; }
                require(aborted && db.head("p").revision() == 2 &&
                        db.lookup(new Scope("p","M02",0,"fail")).status() == Status.NOT_FOUND, "Rollback after revision update");
                db.getWritableDatabase().execSQL("DROP TRIGGER invoke_failure");
            }
            try (var reopened = new CoreFactLedger(context); var other = new CoreFactLedger(context)) {
                require(reopened.lookup(original.scope()).equals(first), "Durable scoped receipt");
                var pool = Executors.newFixedThreadPool(2);
                try {
                    var start = new CountDownLatch(1);
                    var next = meal("p","concurrent",4);
                    var a = pool.submit(() -> { start.await(); return reopened.append(next); });
                    var b = pool.submit(() -> { start.await(); return other.append(next); });
                    start.countDown();
                    require(a.get(15,TimeUnit.SECONDS).equals(b.get(15,TimeUnit.SECONDS)) &&
                            reopened.head("p").revision() == 3 && reopened.head("q").revision() == 0,
                            "Concurrent writers must share receipt");
                } finally { pool.shutdownNow(); }
            }
            require(context.deleteDatabase(DB) && !context.getDatabasePath(DB).exists(),"Erase isolated database");
            output.putString("detail","empty start; one durable receipt; conflict; owner/profile/epoch fences; linked meal; rollback; two writer handles; isolated cleanup");
            output.putString("result","PASS");
            finish(Activity.RESULT_OK,output);
        } catch (Exception | AssertionError e) {
            context.deleteDatabase(DB);
            output.putString("result","FAIL");
            output.putString("reason",e.toString());
            finish(Activity.RESULT_CANCELED,output);
        }
    }
}
