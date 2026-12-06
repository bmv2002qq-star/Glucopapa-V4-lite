package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.CoreFactLedger.Status;

public final class TypedWriterInstrument extends Instrumentation {
    private static final Instant AT = Instant.parse("2026-01-01T00:00:00Z");
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean ok, String task) { if (!ok) throw new AssertionError(task); }

    private static byte[] stored(CoreFactLedger ledger, String profile, String id) {
        try (var q = ledger.getReadableDatabase().rawQuery(
            "SELECT payload FROM core_fact WHERE profile_id=? AND fact_id=?", new String[]{profile,id})) {
            check(q.moveToFirst(),"No scoped payload");
            return q.getBlob(0);
        }
    }
    @Override public void onStart() {
        var context = getTargetContext();
        var result = new Bundle();
        try {
            check(context.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"Not isolated");
            context.deleteDatabase(CoreFactLedger.DB);
            var item = new FactCodec.MealLine("row","item","owner","v1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(BigDecimal.ZERO,null,null,null));
            var m02 = new ConfirmedFactWriter.VerifiedScope("p",0,ConfirmedFactWriter.Role.M02);
            var m03 = new ConfirmedFactWriter.VerifiedScope("p",0,ConfirmedFactWriter.Role.M03);
            var meal = new FactCodec.Meal(List.of(item),"plan-id");
            try (var ledger = new CoreFactLedger(context)) {
                var writer = new ConfirmedFactWriter(ledger);
                check(writer.confirmMeal(m02,"req",AT,AT,meal).status()==Status.PROFILE_ABSENT, "No implicit profile");
                check(ledger.initializeProfile("p"),"Explicit profile setup");
                boolean denied = false;
                try { writer.confirmMeal(m03,"req",AT,AT,meal); } catch (SecurityException e) { denied = true; }
                check(denied && ledger.head("p").revision()==0,"Wrong role left no fact");
                boolean invalid = false;
                try { writer.confirmMeal(m02,"req",AT.plusSeconds(1),AT,meal); }
                catch (IllegalArgumentException e) { invalid = true; }
                check(invalid && ledger.head("p").revision()==0,"Pre-confirmation left no fact");
                var saved = writer.confirmMeal(m02,"req",AT,AT,meal);
                check(saved.revision()==1 && saved.equals(writer.receipt(m02,"req")),"Receipt after meal");
                var decoded = (WorkingFactPayload.MealFact) WorkingFactPayload.decode(stored(ledger,"p",saved.factId()));
                check(meal.equals(decoded.meal()),"Exact nullable meal data from SQLite");
                var shot = new FactCodec.Injection("recorded-medication",FactCodec.InsulinClass.RAPID,
                    BigDecimal.ONE,saved.factId());
                var second = writer.confirmInjection(m03,"same",AT,AT,shot);
                check(second.revision()==2 && writer.confirmInjection(m03,"same",AT,AT,shot).equals(second),
                    "Injection idempotent");
                var recalled = (WorkingFactPayload.InjectionFact) WorkingFactPayload.decode(stored(ledger,"p",second.factId()));
                check(shot.equals(recalled.injection()),"Exact typed injection data from SQLite");
            }
            check(context.deleteDatabase(CoreFactLedger.DB),"Isolated cleanup");
            result.putString("detail","verified scope; no implicit profile; no write before confirmation; nullable typed meal and linked injection round-trip through Android SQLite");
            result.putString("result","PASS");
            finish(Activity.RESULT_OK,result);
        } catch (Exception | AssertionError e) {
            context.deleteDatabase(CoreFactLedger.DB);
            result.putString("result","FAIL");
            result.putString("reason",e.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
