import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;
import org.glukopapa.v4.lite.chart.CgmChart;
public final class CgmChartTest{
    static int count;
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final CgmIntake I=new CgmIntake(Duration.ZERO);
    static final Source A=new Source("synthetic-p1","synthetic-a",true);
    static Reading r(Source s,String id,long minutes,String v){
        Instant t=T.plusSeconds(minutes*60);
        return I.normalize(s,new Raw(id,v==null?null:new BigDecimal(v),Unit.MMOL_L,t,null),t);
    }
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);count++;}
    static CgmChart.Graph graph(List<Reading> r){return CgmChart.project(A.profile(),A.id(),T,T.plusSeconds(3600),T.plusSeconds(3600),Duration.ofMinutes(7),Duration.ofMinutes(10),r);}
    static void reject(Runnable x){try{x.run();}catch(IllegalArgumentException e){count++;return;}throw new AssertionError("Expected rejection");}
    public static void main(String[]args){
        Reading a=r(A,"a",0,"5.100"),b=r(A,"b",5,"6"),c=r(A,"c",15,"7"),d=r(A,"d",20,null),e=r(A,"e",25,"8");
        var g=graph(List.of(e,d,c,b,a,a,r(new Source("synthetic-p2",A.id(),true),"foreign",1,"9"),r(new Source(A.profile(),"synthetic-b",true),"other",1,"9")));
        check(g.segments().size()==3,"split at gaps/unknown");
        check(g.segments().get(0).size()==2&&g.segments().get(0).get(0).mmolL().equals(new BigDecimal("5.100")),"exact canonical and dedupe");
        check(g.gaps().size()==2&&g.gaps().get(0).reason().equals("MISSING_INTERVAL"),"gap status");
        check(g.latest().freshness()==Freshness.STALE&&!g.historyProven(),"stale not history proof");
        var unknown=graph(List.of(a,d));
        check(unknown.latest().quality()==Quality.UNKNOWN&&unknown.latest().mmolL()==null,"latest unknown not fallback");
        var collision=graph(List.of(a,r(A,"other-id",0,"5.1"),b));
        check(collision.gaps().get(0).reason().equals("TIMESTAMP_CONFLICT")&&collision.segments().get(0).size()==1,"timestamp conflict");
        check(graph(List.of(a,r(A,"at-end",60,"5"))).segments().get(0).size()==1,"exclusive end");
        check(graph(List.of()).latest()==null,"no data");
        reject(()->graph(List.of(a,r(A,"a",0,"6"))));
        reject(()->graph(Collections.nCopies(10001,a)));
        System.out.println("PASS CgmChart "+count+"/"+count);
    }
}
