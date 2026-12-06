package org.glukopapa.v4.lite.working;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingFactPayload.*;

public final class WorkingPayloadTest {
    static int tests;
    static void check(boolean ok) { if (!ok) throw new AssertionError("case "+(tests+1)); tests++; }
    static void rejects(Runnable r) {
        try { r.run(); } catch (IllegalArgumentException e) { tests++; return; }
        throw new AssertionError("Expected rejection");
    }
    static FactCodec.MealLine line(String id, String amount) {
        return new FactCodec.MealLine(id,"тест","catalog","v1",FactCodec.Unit.ML,new BigDecimal(amount),
            new FactCodec.Nutrients(BigDecimal.ZERO,null,new BigDecimal("2.00"),null));
    }
    public static void main(String[] args) {
        var m = new MealFact(new FactCodec.Meal(List.of(line("b","1.00"),line("a","1")),"plan"));
        var normal = new MealFact(new FactCodec.Meal(List.of(line("a","1.0"),line("b","1")),"plan"));
        byte[] encoded = encode(m);
        check(Arrays.equals(encoded, encode(normal)));
        var decoded = ((MealFact)decode(encoded)).meal();
        check(decoded.planId().equals("plan") && decoded.items().get(0).rowId().equals("a"));
        var n = decoded.items().get(0).nutrients();
        check(n.proteinG() == null && n.kcal() == null && BigDecimal.ZERO.equals(n.carbsG()));
        check(decoded.items().get(0).unit() == FactCodec.Unit.ML && decoded.items().get(0).source().equals("catalog"));
        var number = new BigDecimal("1000E+32");
        var i = new InjectionFact(new FactCodec.Injection("only-fixture",FactCodec.InsulinClass.BASAL,number,null));
        var restored = ((InjectionFact)decode(encode(i))).injection();
        check(restored.recordedUnits().compareTo(number)==0 && restored.mealFactId()==null &&
            restored.insulinClass()==FactCodec.InsulinClass.BASAL);
        check(Arrays.equals(encode(i),encode(decode(encode(i)))));
        var linkage = new InjectionFact(new FactCodec.Injection("reference",FactCodec.InsulinClass.RAPID,
            BigDecimal.ONE,"10000000-0000-0000-0000-000000000001"));
        check(linkage.equals(decode(encode(linkage))));
        rejects(() -> decode(Arrays.copyOf(encoded,encoded.length+1)));
        rejects(() -> decode(Arrays.copyOf(encoded,encoded.length-1)));
        byte[] version = encoded.clone(); version[0]=2; rejects(() -> decode(version));
        byte[] flag = encoded.clone(); flag[2]=3; rejects(() -> decode(flag));
        byte[] kind = encoded.clone(); kind[1]=3; rejects(() -> decode(kind));
        rejects(() -> decode(new byte[131073]));
        System.out.println("Typed persisted payload PASS: "+tests+" scenarios");
    }
}
