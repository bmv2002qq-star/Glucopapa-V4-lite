package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingJournalPort.Code;

public final class JournalPortInstrument extends Instrumentation {
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean pass, String label) { if (!pass) throw new AssertionError(label); }
    @Override public void onStart() {
        var context = getTargetContext();
        var result = new Bundle();
        try {
            check(context.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"Not isolated");
            context.deleteDatabase(CoreFactLedger.DB);
            try (var ledger = new CoreFactLedger(context)) {
                ledger.initializeProfile("p");
                var writer = new ConfirmedFactWriter(ledger);
                var owner = new ConfirmedFactWriter.VerifiedScope("p",0,ConfirmedFactWriter.Role.M02);
                var meal = new FactCodec.Meal(List.of(new FactCodec.MealLine(
                    "fixture","fixture","fixture","fixture",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null))),null);
                var fst = writer.confirmMeal(owner,"a",T,T,meal);
                var snd = writer.confirmMeal(owner,"b",T.plusSeconds(1),T.plusSeconds(1),meal);
                var active = new AtomicReference<>(new WorkingJournalReader.ReadScope("p",0));
                var uid = new AtomicInteger(20000);
                var clock = new AtomicLong();
                var port = new WorkingJournalPort(active::get,(profile,api) -> api == 1 ? uid.get() : -1,
                    new WorkingJournalReader(ledger),clock::get);
                String lo = T.toString(), hi = T.plusSeconds(2).toString();
                var first = port.read(1,"p",lo,hi,1,null);
                check(first.code()==Code.OK && first.next()!=null && first.entries().equals(
                    List.of(new WorkingJournalPort.Entry(fst.factId(),T,"MEAL"))),"Narrow projection");
                check(port.read(1,"other",lo,hi,1,first.next()).code()==Code.DENIED,"Active profile");
                check(port.read(2,"p",lo,hi,1,first.next()).code()==Code.DENIED,"Version");
                check(port.read(1,"p",lo,hi,9,first.next()).code()==Code.RESTART,"Query binding");
                uid.set(20001);
                check(port.read(1,"p",lo,hi,1,first.next()).code()==Code.RESTART,"UID binding");
                uid.set(20000);
                var second = port.read(1,"p",lo,hi,1,first.next());
                check(second.code()==Code.OK && second.next()==null && second.entries().get(0).id().equals(snd.factId()),"Continuation");
                check(port.read(1,"p",lo,hi,1,first.next()).code()==Code.RESTART,"Consumed cursor");
                var exp = port.read(1,"p",lo,hi,1,null).next();
                clock.addAndGet(120_000);
                check(port.read(1,"p",lo,hi,1,exp).code()==Code.RESTART,"Expiry");
                var stale = port.read(1,"p",lo,hi,1,null).next();
                writer.confirmMeal(owner,"c",T,T,meal);
                var restarted = port.read(1,"p",lo,hi,1,stale);
                check(restarted.code()==Code.RESTART && restarted.entries().isEmpty() && restarted.next()==null,"Stale snapshot");
                var prior = port.read(1,"p",lo,hi,1,null).next();
                ledger.getWritableDatabase().execSQL("UPDATE core_profile SET epoch=1 WHERE profile_id='p'");
                active.set(new WorkingJournalReader.ReadScope("p",1));
                check(port.read(1,"p",lo,hi,1,prior).code()==Code.RESTART,"New epoch");
                check(port.read(1,"p",lo,hi,1,"ZZ").code()==Code.BAD_QUERY,"Invalid token format");
            }
            check(context.deleteDatabase(CoreFactLedger.DB),"Isolated cleanup");
            result.putString("detail","narrow projection; profile, UID and query binding; one use and expiry; changed snapshot and epoch require restart");
            result.putString("result","PASS");
            finish(Activity.RESULT_OK,result);
        } catch (Exception | AssertionError e) {
            context.deleteDatabase(CoreFactLedger.DB);
            result.putString("reason",e.toString());
            result.putString("result","FAIL");
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
