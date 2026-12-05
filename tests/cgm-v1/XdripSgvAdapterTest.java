import org.glukopapa.v4.lite.cgm.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
public final class XdripSgvAdapterTest{
    static int count;
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final CgmIntake INTAKE=new CgmIntake(Duration.ZERO);
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);count++;}
    static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException|ArithmeticException e){count++;return;}throw new AssertionError("Accepted invalid row");}
    static Map<String,Object> row(){var m=new HashMap<String,Object>();m.put("_id","synthetic-id");m.put("type","sgv");m.put("sgv",180);m.put("date",T.toEpochMilli());m.put("units_hint","mmol");m.put("direction","Flat");return m;}
    static XdripSgvAdapter.Batch decode(Map<String,?> m){return XdripSgvAdapter.decode("synthetic-p1",List.of(m),T,INTAKE);}
    public static void main(String[] args){
        var r=row();r.put("verified",true);r.put("sourceId","claimed");
        var b=decode(r);var x=b.readings().get(0);
        check(x.raw().unit()==CgmIntake.Unit.MG_DL&&x.raw().value().compareTo(new BigDecimal("180"))==0,"wire unit fixed");
        check(x.quality()==CgmIntake.Quality.UNVERIFIED_SOURCE&&x.normalizedMmolL()==null,"no loopback trust");
        check(x.key().sourceId().equals(XdripSgvAdapter.SOURCE)&&x.raw().measured().equals(T),"stable source/time");
        check(!b.historyProven()&&INTAKE.snapshot("synthetic-p1").isEmpty(),"no automatic persist or history proof");
        r.put("units_hint","mgdl");check(decode(r).readings().get(0).equals(x),"display hint ignored");
        r.remove("units_hint");check(decode(r).readings().get(0).equals(x),"hint optional");
        for(String k:List.of("_id","date","type")){var m=row();m.remove(k);reject(()->decode(m));}
        var wrong=row();wrong.put("sgv","180");reject(()->decode(wrong));
        var time=row();time.put("date",new BigDecimal("1.5"));reject(()->decode(time));
        var type=row();type.put("type","mbg");reject(()->decode(type));
        var missing=row();missing.remove("sgv");check(decode(missing).readings().get(0).quality()==CgmIntake.Quality.UNKNOWN,"missing not zero");
        check(XdripSgvAdapter.decode("synthetic-p1",List.of(),T,INTAKE).readings().isEmpty(),"empty not history proof");
        reject(()->XdripSgvAdapter.decode("synthetic-p1",Collections.nCopies(1001,row()),T,INTAKE));
        System.out.println("PASS XdripSgvAdapter "+count+"/"+count);
    }
}
