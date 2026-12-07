package org.glukopapa.v4.lite.working;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;

public final class ProposalDraftTest {
    private static void check(boolean condition) { if(!condition) throw new AssertionError("Draft mismatch"); }
    private static void invalid(Runnable fn) {
        try { fn.run(); } catch(IllegalArgumentException e) { return; }
        throw new AssertionError("Invalid draft admitted");
    }
    public static void main(String[] args) {
        var when=Instant.parse("2026-01-01T12:00:00Z");
        var mealLine=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
            new FactCodec.Nutrients(null,null,null,null));
        var m=meal("p",when,new FactCodec.Meal(List.of(mealLine),null));
        check(m.kind()==Kind.MEAL && m.occurred().equals(when) && m.profile().equals("p"));
        var original=m.canonicalCopy();
        var restored=restore(Kind.MEAL,m.requestId(),"p",when,original);
        check(restored.requestId().equals(m.requestId()) && Arrays.equals(restored.canonicalCopy(),original));
        Arrays.fill(original,(byte)0);
        check(Arrays.equals(m.canonicalCopy(),restored.canonicalCopy()));
        invalid(()->restore(Kind.MEAL,m.requestId(),"p",when,original));
        invalid(()->restore(Kind.INJECTION,m.requestId(),"p",when,m.canonicalCopy()));
        invalid(()->restore(Kind.MEAL,m.requestId(),"wrong profile",when,m.canonicalCopy()));
        invalid(()->restore(Kind.MEAL,"wrong-request","p",when,m.canonicalCopy()));
        invalid(()->new CoreEndpoint("bad authority","org.glukopapa.v4.lite.core","a".repeat(64)));
        var i=injection("p",when,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,null));
        check(i.kind()==Kind.INJECTION && !i.requestId().equals(m.requestId()) &&
            Arrays.equals(i.canonicalCopy(),restore(Kind.INJECTION,i.requestId(),"p",when,i.canonicalCopy()).canonicalCopy()));
        System.out.println("PASS 9/9 immutable proposal client and valid pins");
    }
}
