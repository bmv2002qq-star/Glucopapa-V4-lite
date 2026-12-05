import org.glukopapa.v4.lite.plate.PortionLedger;
import org.glukopapa.v4.lite.plate.PortionLedger.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
public final class PortionLedgerTest {
    static int count;
    static BigDecimal n(String s) { return new BigDecimal(s); }
    static final Product A=new Product("synthetic-a","v1","synthetic-source",Unit.G,new Nutrients(n("10"),null,n("0"),n("40")));
    static final Product B=new Product("synthetic-b","v2","synthetic-source",Unit.ML,new Nutrients(null,n("3"),n("2"),null));
    static Portion a(String id,String q) { return new Portion(id,A,Unit.G,n(q)); }
    static void check(boolean b,String label) { if(!b) throw new AssertionError(label); count++; }
    static void reject(Runnable r,String label) {
        try { r.run(); } catch(IllegalArgumentException|NullPointerException e) { count++; return; }
        throw new AssertionError(label);
    }
    public static void main(String[] args) {
        var first=a("row-a","12.5");
        var second=new Portion("row-b",B,Unit.ML,n("50"));
        var r=PortionLedger.nutrition(List.of(first,second));
        check(r.carbsG().knownSum().compareTo(n("1.25"))==0 && r.carbsG().unknownCount()==1,"known subtotal");
        check(r.lines().get(0).proteinG()==null,"unknown remains null");
        check(r.lines().get(0).fatG().signum()==0,"known zero");
        check(r.proteinG().knownSum().compareTo(n("1.5"))==0 && r.proteinG().unknownCount()==1,"ml portion");
        check(r.kcal().knownSum().compareTo(n("5"))==0 && r.kcal().unknownCount()==1,"kcal partial");
        check(r.lines().get(1).productVersion().equals("v2") && r.lines().get(1).source().equals("synthetic-source"),"provenance");
        check(PortionLedger.nutrition(List.of(second)).carbsG().knownSum()==null,"unknown total");
        reject(()->new Portion("x",A,Unit.ML,n("1")),"no invented density");
        reject(()->a("x","0"),"zero portion");
        reject(()->a("x","-1"),"negative portion");
        reject(()->a("x","1.0001"),"scale cap");
        reject(()->PortionLedger.nutrition(List.of(first,first)),"duplicate row");
        reject(()->new Product("x","v1","",Unit.G,new Nutrients(null,null,null,null)),"source required");
        reject(()->new Nutrients(n("-1"),null,null,null),"negative nutrient");
        var plan=new Plan("plan",List.of(a("plan-row","100")));
        var actual=new ArrayList<Portion>(); actual.add(a("actual-row","25"));
        var t=Instant.parse("2026-01-01T00:00:00Z");
        var draft=PortionLedger.prepareRecorded("r",plan,t,actual);
        check(draft.nutrition().carbsG().knownSum().compareTo(n("2.5"))==0,"actual not plan");
        check(draft.optionalPlanId().equals("plan") && draft.occurredAt().equals(t),"actual time and link");
        check(plan.intended().get(0).quantity().equals(n("100")),"plan unchanged");
        actual.clear();
        check(draft.actual().size()==1,"immutable draft");
        reject(()->PortionLedger.prepareRecorded("r",plan,t,List.of()),"no implicit plan commit");
        reject(()->PortionLedger.prepareRecorded("r",plan,null,List.of(first)),"time required");
        check(PortionLedger.prepareRecorded("manual",null,t,List.of(first)).optionalPlanId()==null,"manual actual without plan");
        System.out.println("PASS PortionLedger "+count+"/"+count);
    }
}
