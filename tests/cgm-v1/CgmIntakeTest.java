import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;
import java.math.BigDecimal;
import java.time.*;
public final class CgmIntakeTest {
    static int count;
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final Source A=new Source("synthetic-p1","synthetic-a",true);
    static Raw raw(String id,String value,Unit u,Instant t){return new Raw(id,value==null?null:new BigDecimal(value),u,t,null);}
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);count++;}
    public static void main(String[] args){
        var intake=new CgmIntake(Duration.ofSeconds(5));
        var r=intake.accept(A,raw("event","180",Unit.MG_DL,T),T);
        check(r.disposition()==Disposition.INSERTED,"insert");
        check(r.retained().normalizedMmolL().compareTo(new BigDecimal("10"))==0,"unit convention");
        check(r.retained().raw().value().equals(new BigDecimal("180")),"raw retained");
        var dup=intake.accept(A,raw("event","180.0",Unit.MG_DL,T),T.plusSeconds(1));
        check(dup.disposition()==Disposition.DUPLICATE&&dup.retained().equals(r.retained()),"stable duplicate");
        var conflict=intake.accept(A,raw("event","181",Unit.MG_DL,T),T.plusSeconds(1));
        check(conflict.disposition()==Disposition.CONFLICT&&conflict.retained().equals(r.retained()),"conflict no overwrite");
        check(intake.accept(new Source("synthetic-p1","synthetic-b",true),raw("event","180",Unit.MG_DL,T),T).disposition()==Disposition.INSERTED,"different source distinct");
        check(intake.accept(new Source("synthetic-p2","synthetic-a",true),raw("event","180",Unit.MG_DL,T),T).disposition()==Disposition.INSERTED,"different profile distinct");
        check(intake.snapshot("synthetic-p1").size()==2&&intake.snapshot("synthetic-p2").size()==1,"scope");
        check(intake.normalize(A,raw("mmol","7.123",Unit.MMOL_L,T),T).normalizedMmolL().equals(new BigDecimal("7.123")),"no second conversion");
        for(var q:new Raw[]{raw("unknown",null,Unit.MMOL_L,T),raw("unknown","5",Unit.UNKNOWN,T)}){
            var x=intake.normalize(A,q,T);check(x.quality()==Quality.UNKNOWN&&x.normalizedMmolL()==null,"unknown");
        }
        for(var q:new Raw[]{raw("invalid","0",Unit.MMOL_L,T),raw("invalid","-1",Unit.MMOL_L,T),raw("invalid","5",Unit.MMOL_L,T.plusSeconds(6))}){
            var x=intake.normalize(A,q,T);check(x.quality()==Quality.INVALID&&x.normalizedMmolL()==null,"invalid");
        }
        var unverified=intake.normalize(new Source("synthetic-p1","synthetic-a",false),raw("u","5",Unit.MMOL_L,T),T);
        check(unverified.quality()==Quality.UNVERIFIED_SOURCE&&unverified.normalizedMmolL()==null,"unverified hidden");
        check(CgmIntake.freshness(r.retained(),T.plusSeconds(300),Duration.ofSeconds(300))==Freshness.FRESH,"boundary");
        check(CgmIntake.freshness(r.retained(),T.plusSeconds(301),Duration.ofSeconds(300))==Freshness.STALE,"stale");
        check(CgmIntake.freshness(r.retained(),T.minusSeconds(1),Duration.ofSeconds(300))==Freshness.UNKNOWN,"clock rollback");
        check(CgmIntake.freshness(unverified,T,Duration.ofSeconds(300))==Freshness.UNKNOWN,"unverified freshness");
        check(intake.accept(new Source("synthetic-p1","synthetic-a",false),raw("event","180",Unit.MG_DL,T),T).disposition()==Disposition.CONFLICT,"trust change not silent");
        System.out.println("PASS CgmIntake "+count+"/"+count);
    }
}
