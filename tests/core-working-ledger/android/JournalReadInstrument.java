package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingJournalReader.*;

public final class JournalReadInstrument extends Instrumentation {
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final FactCodec.Meal MEAL = new FactCodec.Meal(List.of(
        new FactCodec.MealLine("row","test","source","v1",FactCodec.Unit.G,BigDecimal.ONE,
        new FactCodec.Nutrients(null,BigDecimal.ZERO,null,null))), null);
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean yes, String label) { if (!yes) throw new AssertionError(label); }

    @Override public void onStart() {
        var c = getTargetContext();
        var out = new Bundle();
        try {
            check(c.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"Not isolated");
            c.deleteDatabase(CoreFactLedger.DB);
            var ps = new ReadScope("p",0);
            var qs = new ReadScope("q",0);
            var range = new Query(T,T.plusSeconds(1),2);
            try (var ledger = new CoreFactLedger(c)) {
                var reader = new WorkingJournalReader(ledger);
                check(reader.page(ps,range,null).status()==Status.ABSENT,"No implicit profile");
                ledger.initializeProfile("p"); ledger.initializeProfile("q");
                var writer = new ConfirmedFactWriter(ledger);
                var m = new ConfirmedFactWriter.VerifiedScope("p",0,ConfirmedFactWriter.Role.M02);
                var other = new ConfirmedFactWriter.VerifiedScope("q",0,ConfirmedFactWriter.Role.M02);
                Instant later = T.plusNanos(900_000);
                Instant early = T.plusNanos(1);
                var c3 = writer.confirmMeal(m,"later",later,later,MEAL);
                var c0 = writer.confirmMeal(m,"whole-second",T,T,MEAL);
                var c2 = writer.confirmMeal(m,"early",early,early,MEAL);
                var c1 = writer.confirmMeal(m,"earlysame",early,early,MEAL);
                writer.confirmMeal(m,"right-bound",T.plusSeconds(1),T.plusSeconds(1),MEAL);
                writer.confirmMeal(m,"before",T.minusNanos(1),T,MEAL);
                writer.confirmMeal(other,"q",T,T,MEAL);
                var tied = java.util.stream.Stream.of(c1.factId(),c2.factId()).sorted().toList();
                var first = reader.page(ps,range,null);
                check(first.status()==Status.OK && first.revision()==6 && first.next()!=null &&
                      first.facts().stream().map(Fact::id).toList().equals(List.of(c0.factId(),tied.get(0))),"First page time/tie");
                var next = reader.page(ps,range,first.next());
                check(next.status()==Status.OK && next.next()==null &&
                      next.facts().stream().map(Fact::id).toList().equals(List.of(tied.get(1),c3.factId())),"Second page boundary");
                check(reader.page(qs,range,first.next()).status()==Status.WRONG_CONTINUATION &&
                    reader.page(ps,new Query(T,T.plusSeconds(2),2),first.next()).status()==Status.WRONG_CONTINUATION,
                    "Continuation scope");
                var qView = reader.page(qs,range,null);
                check(qView.revision()==1 && qView.facts().size()==1 && qView.next()==null,"Profile filtered");
                var head=ledger.head("p");
                var qHead=ledger.head("q");
                var exact=reader.exactFact(ps,head,0,c2.factId());
                check(exact!=null && exact.id().equals(c2.factId()) && exact.occurred().equals(early),
                    "Exact lookup among neighboring records at identical time");
                check(reader.exactFact(qs,qHead,0,c2.factId())==null
                    && reader.exactFact(ps,head,1,c2.factId())==null
                    && reader.exactFact(ps,head,0,"invalid") == null,"Foreign, wrong sequence or malformed lookup denied");
                var payload = (WorkingFactPayload.MealFact) first.facts().get(0).payload();
                check(payload.meal().items().get(0).nutrients().carbsG()==null,"No synthesized number");
                writer.confirmMeal(m,"outside",T.plusSeconds(5),T.plusSeconds(5),MEAL);
                check(reader.exactFact(ps,head,0,c2.factId())==null,"Stale exact lookup denied");
                check(reader.page(ps,range,first.next()).status()==Status.STALE_SNAPSHOT,"Changed revision fence");
                ledger.getWritableDatabase().execSQL("UPDATE core_profile SET epoch=1 WHERE profile_id='p'");
                check(reader.page(ps,range,null).status()==Status.STALE_EPOCH,"Old epoch");
                var current = new ReadScope("p",1);
                ledger.append(new CoreFactLedger.Command(new CoreFactLedger.Scope("p","M02",1,"corrupt"),
                    CoreFactLedger.Kind.MEAL,T.plusNanos(1000),T.plusNanos(1000),null,new byte[]{9,9,9}));
                var damaged = reader.page(current,new Query(T,T.plusSeconds(1),10),null);
                check(damaged.status()==Status.DAMAGED_RECORD && damaged.facts().isEmpty() && damaged.next()==null,
                    "Corruption denied whole page");
                var empty = reader.page(qs,new Query(T.plusSeconds(1),T.plusSeconds(2),1),null);
                check(empty.status()==Status.OK && empty.facts().isEmpty() && empty.next()==null,"Empty bounded result");
            }
            check(c.deleteDatabase(CoreFactLedger.DB),"Isolated cleanup");
            out.putString("detail","exact same-time row; wrong scope/sequence and stale exact lookup rejected; half-open UTC nanosecond range; stable two-page ties; stale query fences; corrupt row fails whole page; no fake values");
            out.putString("result","PASS");
            finish(Activity.RESULT_OK,out);
        } catch (Exception | AssertionError e) {
            c.deleteDatabase(CoreFactLedger.DB);
            out.putString("reason",e.toString());
            out.putString("result","FAIL");
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
