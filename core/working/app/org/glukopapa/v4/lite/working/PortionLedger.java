package org.glukopapa.v4.lite.plate;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Nutrition recordkeeping, not a treatment or insulin calculator. */
public final class PortionLedger {
    private PortionLedger() {}
    public enum Unit { G, ML }
    public record Nutrients(BigDecimal carbsG,BigDecimal proteinG,BigDecimal fatG,BigDecimal kcal) {
        public Nutrients {
            for(BigDecimal v:new BigDecimal[]{carbsG,proteinG,fatG,kcal}) {
                if(v!=null && (v.signum()<0 || v.scale()>6 || v.compareTo(new BigDecimal("1000000"))>0))
                    throw new IllegalArgumentException("Invalid nutrient");
            }
        }
    }
    public record Product(String id,String version,String source,Unit basis,Nutrients per100) {
        public Product {
            id=checked(id); version=checked(version); source=checked(source);
            Objects.requireNonNull(basis); Objects.requireNonNull(per100);
        }
    }
    public record Portion(String rowId,Product product,Unit unit,BigDecimal quantity) {
        public Portion {
            rowId=checked(rowId); Objects.requireNonNull(product); Objects.requireNonNull(unit); Objects.requireNonNull(quantity);
            if(unit!=product.basis() || quantity.signum()<=0 || quantity.scale()>3 ||
               quantity.compareTo(new BigDecimal("1000000"))>0) throw new IllegalArgumentException("Invalid portion or incompatible units");
        }
    }
    public record Line(String rowId,String productId,String source,String productVersion,Unit unit,BigDecimal quantity,
        BigDecimal carbsG,BigDecimal proteinG,BigDecimal fatG,BigDecimal kcal) {}
    public record Subtotal(BigDecimal knownSum,int knownCount,int unknownCount) {}
    public record Nutrition(List<Line> lines,Subtotal carbsG,Subtotal proteinG,Subtotal fatG,Subtotal kcal) {}
    public record Plan(String planId,List<Portion> intended) {
        public Plan { planId=checked(planId); intended=validated(intended); }
    }
    public record RecordedDraft(String requestId,String optionalPlanId,Instant occurredAt,List<Portion> actual,Nutrition nutrition) {}
    private static String checked(String x) {
        if(x==null || x.isBlank() || x.length()>256) throw new IllegalArgumentException("Missing identifier/provenance");
        return x;
    }
    private static List<Portion> validated(List<Portion> list) {
        List<Portion> copy=List.copyOf(list);
        if(copy.isEmpty() || copy.size()>500) throw new IllegalArgumentException("Invalid line count");
        var seen=new HashSet<String>();
        for(Portion p:copy) if(!seen.add(p.rowId())) throw new IllegalArgumentException("Duplicate row");
        return copy;
    }
    private static BigDecimal scale(BigDecimal per100,BigDecimal quantity) {
        return per100==null?null:per100.multiply(quantity).movePointLeft(2);
    }
    private static final class Total {
        BigDecimal sum; int known,unknown;
        void add(BigDecimal v) { if(v==null) unknown++; else { sum=sum==null?v:sum.add(v); known++; } }
        Subtotal result() { return new Subtotal(sum,known,unknown); }
    }
    public static Nutrition nutrition(List<Portion> portions) {
        var rows=new java.util.ArrayList<Line>();
        var c=new Total(); var p=new Total(); var f=new Total(); var k=new Total();
        for(Portion x:validated(portions)) {
            Product product=x.product(); Nutrients n=product.per100();
            var line=new Line(x.rowId(),product.id(),product.source(),product.version(),x.unit(),x.quantity(),
                scale(n.carbsG(),x.quantity()),scale(n.proteinG(),x.quantity()),scale(n.fatG(),x.quantity()),scale(n.kcal(),x.quantity()));
            rows.add(line); c.add(line.carbsG()); p.add(line.proteinG()); f.add(line.fatG()); k.add(line.kcal());
        }
        return new Nutrition(List.copyOf(rows),c.result(),p.result(),f.result(),k.result());
    }
    public static org.glukopapa.v4.lite.contract.FactIntent.Intent intent(
            org.glukopapa.v4.lite.contract.FactIntent.Key key,RecordedDraft draft) {
        if(!key.requestId().equals(draft.requestId()))throw new IllegalArgumentException("Wrong request ID");
        var rows=new java.util.ArrayList<org.glukopapa.v4.lite.contract.FactCodec.MealLine>();
        // Derive the encoded payload from the actual portions; never trust the supplied derived subtotal.
        for(Line x:nutrition(draft.actual()).lines()) {
            rows.add(new org.glukopapa.v4.lite.contract.FactCodec.MealLine(x.rowId(),x.productId(),x.source(),x.productVersion(),
                org.glukopapa.v4.lite.contract.FactCodec.Unit.valueOf(x.unit().name()),x.quantity(),
                new org.glukopapa.v4.lite.contract.FactCodec.Nutrients(x.carbsG(),x.proteinG(),x.fatG(),x.kcal())));
        }
        String digest=org.glukopapa.v4.lite.contract.FactCodec.mealDigest(
            new org.glukopapa.v4.lite.contract.FactCodec.Meal(rows,draft.optionalPlanId()),draft.occurredAt());
        return org.glukopapa.v4.lite.contract.FactIntent.draft(key,
            org.glukopapa.v4.lite.contract.FactIntent.Kind.MEAL,digest,draft.occurredAt());
    }
    /** Explicit actual input required; never records a plan or authorizes a physical action.
     *  CORE is responsible for durable confirmation, receipt and idempotency.
     */
    public static RecordedDraft prepareRecorded(String requestId,Plan optionalPlan,Instant actualTime,List<Portion> actual) {
        checked(requestId); Objects.requireNonNull(actualTime);
        List<Portion> copy=validated(actual);
        return new RecordedDraft(requestId,optionalPlan==null?null:optionalPlan.planId(),actualTime,copy,nutrition(copy));
    }
}
