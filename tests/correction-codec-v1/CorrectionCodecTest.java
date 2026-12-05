import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
public final class CorrectionCodecTest{
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z"),C=T.plusSeconds(1);
    static final Key K=new Key("synthetic-p1",Actor.M01,"synthetic-request",0);
    static int count;
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);count++;}
    static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException|NullPointerException e){count++;return;}throw new AssertionError("Accepted invalid command");}
    static Request cmd(Key k,String fact,long version,State state,Instant at,Instant occurred,Replacement p){
        return new Request(k,fact,Actor.M02,Kind.MEAL,version,state,at,occurred,p);
    }
    static Meal meal(String v){
        var n=new FactCodec.Nutrients(new BigDecimal(v),null,null,null);
        return new Meal(new FactCodec.Meal(List.of(new FactCodec.MealLine("synthetic-row","synthetic-food","synthetic-source","v1",FactCodec.Unit.G,BigDecimal.ONE,n)),null));
    }
    public static void main(String[] args){
        var r=cmd(K,"synthetic-f",1,State.CONFIRMED,C,T,meal("0.1"));
        String d=CorrectionCodec.digest(r);
        check(d.equals(CorrectionCodec.digest(cmd(K,"synthetic-f",1,State.CONFIRMED,C,T,meal("0.10")))),"canonical decimal");
        check(!d.equals(CorrectionCodec.digest(cmd(K,"synthetic-f",1,State.CONFIRMED,C,T,meal("0.2")))),"payload bound");
        for(Request changed:List.of(
            cmd(K,"synthetic-other",1,State.CONFIRMED,C,T,meal("0.1")),
            cmd(K,"synthetic-f",2,State.CONFIRMED,C,T,meal("0.1")),
            cmd(K,"synthetic-f",1,State.CONFIRMED,C.plusNanos(1),T,meal("0.1")),
            cmd(K,"synthetic-f",1,State.CONFIRMED,C,T.minusNanos(1),meal("0.1")),
            cmd(new Key("synthetic-p2",Actor.M01,"synthetic-request",0),"synthetic-f",1,State.CONFIRMED,C,T,meal("0.1")),
            cmd(new Key("synthetic-p1",Actor.M02,"synthetic-request",0),"synthetic-f",1,State.CONFIRMED,C,T,meal("0.1")),
            cmd(new Key("synthetic-p1",Actor.M01,"synthetic-other",0),"synthetic-f",1,State.CONFIRMED,C,T,meal("0.1")),
            cmd(new Key("synthetic-p1",Actor.M01,"synthetic-request",1),"synthetic-f",1,State.CONFIRMED,C,T,meal("0.1")),
            cmd(K,"synthetic-f",1,State.VOIDED,C,null,null)))
            check(!d.equals(CorrectionCodec.digest(changed)),"operation binding");
        reject(()->cmd(K,"synthetic-f",1,State.VOIDED,C,T,meal("0.1")));
        reject(()->cmd(K,"synthetic-f",1,State.CONFIRMED,C,null,null));
        reject(()->cmd(K,"synthetic-f",1,State.CONFIRMED,T.minusNanos(1),T,meal("0.1")));
        reject(()->cmd(new Key("synthetic-p1",Actor.M03,"r",0),"synthetic-f",1,State.VOIDED,C,null,null));
        reject(()->cmd(K,"synthetic-f",9007199254740991L,State.VOIDED,C,null,null));
        var receipt=new Receipt(K,"synthetic-f",Actor.M02,Kind.MEAL,1,2,State.CONFIRMED,3,d);
        check(CorrectionCodec.matches(r,receipt,0),"matching receipt");
        check(!CorrectionCodec.matches(r,receipt,1),"stale epoch");
        check(!CorrectionCodec.matches(r,new Receipt(K,"synthetic-other",Actor.M02,Kind.MEAL,1,2,State.CONFIRMED,3,d),0),"wrong fact");
        check(!CorrectionCodec.matches(r,new Receipt(K,"synthetic-f",Actor.M02,Kind.MEAL,1,2,State.VOIDED,3,d),0),"wrong state");
        check(!CorrectionCodec.matches(r,new Receipt(K,"synthetic-f",Actor.M02,Kind.MEAL,1,2,State.CONFIRMED,3,"b".repeat(64)),0),"wrong digest");
        reject(()->new Receipt(K,"synthetic-f",Actor.M02,Kind.MEAL,1,3,State.CONFIRMED,3,d));
        System.out.println("PASS CorrectionCodec "+count+"/"+count);
    }
}
