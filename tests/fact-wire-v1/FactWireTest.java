import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.contract.*;
import org.glukopapa.v4.lite.wire.FactWire;
import org.glukopapa.v4.lite.wire.FactWire.*;
public final class FactWireTest {
    static int count;
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);count++;}
    static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException e){count++;return;}throw new AssertionError("Unexpected acceptance");}
    static BigDecimal n(String s){return new BigDecimal(s);}
    static FactCodec.MealLine row(String id,String qty,BigDecimal carbs){return new FactCodec.MealLine(id,"synthetic-product","synthetic-source","synthetic-v1",FactCodec.Unit.G,n(qty),new FactCodec.Nutrients(carbs,null,n("0"),null));}
    public static void main(String[] args){
        var m=new FactCodec.Meal(List.of(row("synthetic-b","2.00",null),row("synthetic-a","1",n("0.123456789"))),"synthetic-plan");
        var s=new Submit("synthetic-request","synthetic-p1",0,T,T,new MealData(m,m.totals()));
        byte[] bytes=FactWire.encodeRequest(s);
        var decoded=(Submit)FactWire.decodeRequest(bytes);
        var dm=(MealData)decoded.payload();
        check(Arrays.equals(bytes,FactWire.encodeRequest(decoded)),"canonical request round trip");
        check(FactCodec.mealDigest(m,T).equals(FactCodec.mealDigest(dm.meal(),decoded.occurred())),"same digest");
        check(dm.declaredTotals().carbsG()==null&&dm.meal().items().get(0).nutrients().carbsG().compareTo(n("0.123456789"))==0,"decimal/null fidelity");
        var i=new Submit("synthetic-request","synthetic-p1",0,T,T.plusNanos(1),new InjectionData(new FactCodec.Injection("synthetic-med",FactCodec.InsulinClass.RAPID,n("1"),null)));
        check(FactWire.decodeRequest(FactWire.encodeRequest(i)).equals(i),"injection roundtrip");
        var lookup=new Lookup("synthetic-request","synthetic-p1",0);
        check(FactWire.decodeRequest(FactWire.encodeRequest(lookup)).equals(lookup),"lookup");
        var k=new FactIntent.Key("synthetic-p1","M02","synthetic-request",0);
        var c=new Committed(new FactIntent.Receipt(k,"a".repeat(64),FactIntent.Outcome.COMMITTED,"synthetic-fact",1L),1);
        check(FactWire.decodeResponse(FactWire.encodeResponse(c)).equals(c),"receipt");
        for(Code code:Code.values()){
            var error=new FactWire.Error(code);check(FactWire.decodeResponse(FactWire.encodeResponse(error)).equals(error),"minimal error");
        }
        reject(()->FactWire.decodeRequest(FactWire.encodeResponse(c)));
        reject(()->FactWire.decodeResponse(bytes));
        reject(()->FactWire.decodeRequest(Arrays.copyOf(bytes,bytes.length+1)));
        reject(()->FactWire.decodeRequest(Arrays.copyOf(bytes,bytes.length-1)));
        reject(()->FactWire.decodeRequest(new byte[FactWire.MAX_PACKET+1]));
        reject(()->FactWire.decodeRequest(null));
        byte[] badVersion=bytes.clone();badVersion[7]=2;reject(()->FactWire.decodeRequest(badVersion));
        byte[] badTag=bytes.clone();badTag[8]=99;reject(()->FactWire.decodeRequest(badTag));
        byte[] badLength=bytes.clone();Arrays.fill(badLength,9,13,(byte)127);reject(()->FactWire.decodeRequest(badLength));
        byte[] badUtf8=bytes.clone();badUtf8[13]=(byte)0xff;reject(()->FactWire.decodeRequest(badUtf8));
        reject(()->new Submit("r","p",0,T,T.minusNanos(1),i.payload()));
        reject(()->new Lookup("r","p",-1));
        reject(()->new Lookup("r","p",9007199254740992L));
        var huge=new ArrayList<FactCodec.MealLine>();
        String large="x".repeat(256);
        for(int j=0;j<500;j++)huge.add(new FactCodec.MealLine("synthetic-"+j,large,large,large,FactCodec.Unit.G,n("1"),new FactCodec.Nutrients(null,null,null,null)));
        var big=new FactCodec.Meal(huge,null);
        reject(()->FactWire.encodeRequest(new Submit("r","p",0,T,T,new MealData(big,big.totals()))));
        System.out.println("PASS FactWire "+count+"/"+count);
    }
}
