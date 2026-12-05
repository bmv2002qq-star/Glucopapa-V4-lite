package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.chart.CgmChart;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;
final class CgmFixtureProof{
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final Source A=new Source("synthetic-p1","synthetic-source-a",true),
        B=new Source("synthetic-p1","synthetic-source-b",false),
        P=new Source("synthetic-p2","synthetic-source-a",true);
    static Raw raw(String id,String n,Unit u,Instant t){return new Raw("synthetic-"+id,n==null?null:new BigDecimal(n),u,t,null);}
    static void check(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    static Raw first(){return raw("one","180.00",Unit.MG_DL,T);}
    static String verify(CgmFixtureStore s)throws Exception{
        var a=s.snapshot(A.profile());var b=s.snapshot(P.profile());
        check(a.revision()==5&&b.revision()==5&&a.readings().size()==4&&b.readings().size()==1,"Revision or scope");
        Reading r=a.readings().stream().filter(x->x.key().sourceId().equals(A.id())&&x.raw().eventId().equals(first().eventId())).findFirst().orElseThrow();
        check(r.raw().value().equals(new BigDecimal("180.00"))&&r.normalizedMmolL().compareTo(BigDecimal.TEN)==0&&r.received().equals(T),"Raw fidelity");
        check(CgmIntake.freshness(r,T.plusSeconds(301),Duration.ofSeconds(300))==Freshness.STALE,"Freshness derived");
        check(a.readings().stream().anyMatch(x->x.quality()==Quality.UNVERIFIED_SOURCE&&x.normalizedMmolL()==null),"Unverified hidden");
        check(a.readings().stream().anyMatch(x->x.quality()==Quality.UNKNOWN&&x.raw().value()==null),"Unknown retained");
        check(a.readings().stream().anyMatch(x->x.quality()==Quality.INVALID&&x.raw().value().signum()==0),"Invalid retained");
        var replay=s.accept(A,List.of(raw("one","180",Unit.MG_DL,T)),T.plusSeconds(1),false);
        check(replay.get(0).disposition()==Disposition.DUPLICATE&&replay.get(0).retained().equals(r),"Durable duplicate");
        var conflict=s.accept(A,List.of(raw("one","181",Unit.MG_DL,T)),T.plusSeconds(1),false);
        check(conflict.get(0).disposition()==Disposition.CONFLICT&&conflict.get(0).retained().equals(r),"Conflict not overwrite");
        check(s.snapshot(A.profile()).equals(a),"No revision change");
        var graph=CgmChart.project(A.profile(),A.id(),T.minusSeconds(900),T.plusSeconds(1),T.plusSeconds(301),
            Duration.ofMinutes(7),Duration.ofMinutes(5),a.readings());
        check(graph.segments().size()==1&&graph.segments().get(0).size()==1&&graph.gaps().size()==2,"Stored quality projection");
        check(graph.latest().quality()==Quality.VALID&&graph.latest().freshness()==Freshness.STALE&&
            graph.latest().mmolL().compareTo(BigDecimal.TEN)==0&&!graph.historyProven(),"Stored latest graph status");
        var other=CgmChart.project(B.profile(),B.id(),T.minusSeconds(900),T.plusSeconds(1),T.plusSeconds(301),
            Duration.ofMinutes(7),Duration.ofMinutes(5),a.readings());
        check(other.segments().isEmpty()&&other.latest().quality()==Quality.UNVERIFIED_SOURCE&&other.latest().mmolL()==null,"Unverified source cannot become chart point");
        byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest((a.toString()+b.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(digest);
    }
    static String run(Context context,String mode)throws Exception{
        if("seed".equals(mode)){
            context.deleteDatabase(CgmFixtureStore.DB);
            try(var s=new CgmFixtureStore(context)){
                try{s.accept(A,List.of(first()),T,true);throw new AssertionError("No injected failure");}
                catch(IllegalStateException expected){check(expected.getMessage().equals("Injected rollback"),"Unexpected failure");}
                check(s.snapshot(A.profile()).revision()==0&&s.snapshot(A.profile()).readings().isEmpty(),"Rollback");
                s.accept(A,List.of(first(),raw("missing",null,Unit.MMOL_L,T.minusSeconds(600)),raw("invalid","0",Unit.MMOL_L,T.minusSeconds(300))),T,false);
                s.accept(B,List.of(first()),T,false);
                s.accept(P,List.of(first()),T,false);
                return verify(s);
            }
        }
        if("verify".equals(mode)){
            try(var s=new CgmFixtureStore(context)){return verify(s);}
            finally{context.deleteDatabase(CgmFixtureStore.DB);}
        }
        throw new IllegalArgumentException("Invalid mode");
    }
}
