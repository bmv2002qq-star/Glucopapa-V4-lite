import org.glukopapa.v4.lite.contract.*;
import org.glukopapa.v4.lite.contract.FactCodec.*;
import org.glukopapa.v4.lite.plate.PortionLedger;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
public final class FactCodecTest {
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static int count;
    static BigDecimal n(String s){return new BigDecimal(s);}
    static MealLine row(String id,String qty,BigDecimal carbs){return new MealLine(id,"synthetic-product","synthetic-source","v1",Unit.G,n(qty),new Nutrients(carbs,null,n("0"),null));}
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);count++;}
    static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException e){count++;return;}throw new AssertionError("Unexpected acceptance");}
    public static void main(String[] args){
        var a=row("a","1.00",n("0.10"));var b=row("b","2",null);
        var meal=new Meal(List.of(a,b),null);
        String d=FactCodec.mealDigest(meal,T);
        check(d.equals(FactCodec.mealDigest(new Meal(List.of(b,row("a","1",n("0.1"))),null),T)),"row order and decimals canonical");
        check(!d.equals(FactCodec.mealDigest(new Meal(List.of(a,row("b","2",n("0"))),null),T)),"unknown distinct from zero");
        check(meal.totals().carbsG()==null && meal.totals().fatG().signum()==0,"totals");
        check(!d.equals(FactCodec.mealDigest(new Meal(List.of(a,b),"plan"),T)),"plan binding");
        check(!d.equals(FactCodec.mealDigest(meal,T.plusNanos(1))),"time binding");
        reject(()->new Meal(List.of(a,a),null));
        reject(()->row("x","0",null));
        reject(()->row("x","1",n("-1")));
        reject(()->row("\uD800","1",null));
        var key=new FactIntent.Key("synthetic","M02","request",0);
        var draft=FactIntent.draft(key,FactIntent.Kind.MEAL,d,T);
        String confirmed=FactIntent.confirmExistingFact(draft,T).digest();
        check(confirmed.equals(FactCodec.confirmedDigest(key,FactIntent.Kind.MEAL,d,T,T)),"independent recomputation");
        check(!confirmed.equals(FactCodec.confirmedDigest(key,FactIntent.Kind.MEAL,d,T,T.plusNanos(1))),"confirmation time binding");
        for(var k:List.of(new FactIntent.Key("other","M02","request",0),new FactIntent.Key("synthetic","M02","other",0),new FactIntent.Key("synthetic","M02","request",1)))
            check(!confirmed.equals(FactCodec.confirmedDigest(k,FactIntent.Kind.MEAL,d,T,T)),"scope binding");
        var p=new PortionLedger.Product("synthetic-product","v1","synthetic-source",PortionLedger.Unit.G,new PortionLedger.Nutrients(n("10"),null,n("0"),null));
        var actual=List.of(new PortionLedger.Portion("a",p,PortionLedger.Unit.G,n("1")));
        var draftMeal=PortionLedger.prepareRecorded("request",null,T,actual);
        var shared=PortionLedger.intent(key,draftMeal);
        check(shared.digest().equals(FactCodec.mealDigest(new Meal(List.of(row("a","1",n("0.1"))),null),T)),"M02 codec");
        var fake=new PortionLedger.RecordedDraft("request",null,T,actual,null);
        check(PortionLedger.intent(key,fake).digest().equals(shared.digest()),"derived values independently recomputed");
        reject(()->PortionLedger.intent(new FactIntent.Key("synthetic","M02","other",0),draftMeal));
        System.out.println("PASS FactCodec "+count+"/"+count);
    }
}
