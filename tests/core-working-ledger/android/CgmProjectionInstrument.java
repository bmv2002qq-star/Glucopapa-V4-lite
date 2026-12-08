package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.glukopapa.v4.lite.cgm.CgmIntake;

public final class CgmProjectionInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    private static WorkingCgmStore.Sample row(String event,String raw,WorkingCgmStore.Unit unit,long measured){
        return new WorkingCgmStore.Sample(event,new BigDecimal(raw),unit,measured,measured+500);
    }
    private static WorkingCgmProjection.Result project(WorkingCgmStore store,String profile,
            Optional<WorkingCgmStore.Source> source,int limit) {
        return WorkingCgmProjection.read(store,profile,source,Instant.ofEpochMilli(1000),
            Instant.ofEpochMilli(8000),Instant.ofEpochMilli(9000),Duration.ofMillis(1600),Duration.ofMillis(1500),limit);
    }
    @Override public void onStart(){
        var context=getTargetContext();var result=new Bundle();
        try {
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),
                "Disposable API 36 only");
            var exact=new WorkingCgmStore.Source("fixture.source","fixture.data","a".repeat(64),10,"fixture-release-10","1".repeat(64));
            var wrong=new WorkingCgmStore.Source("fixture.source","fixture.data","b".repeat(64),10,"fixture-release-10","1".repeat(64));
            var mg=WorkingCgmStore.Unit.MG_DL;var mmol=WorkingCgmStore.Unit.MMOL_L;
            try(var store=new WorkingCgmStore(context)){
                check(project(store,"chart",Optional.of(exact),16).status()==WorkingCgmProjection.Status.NO_LOCAL_ROWS,"No sample by default");
                store.remember("chart",exact,row("before","90",mg,999));
                store.remember("chart",exact,row("a","108",mg,1000));
                store.remember("chart",exact,row("b","6.25",mmol,2000));
                store.remember("chart",exact,row("c","6.1",mmol,5000));
                store.remember("chart",exact,row("d","6.2",mmol,5100));
                store.remember("chart",exact,row("e","6.3",mmol,5100));
                store.remember("chart",exact,row("f","6.4",mmol,6500));
                store.remember("chart",exact,row("after","99",mg,8000));
            }
            try(var store=new WorkingCgmStore(context)){
                var unapproved=project(store,"chart",Optional.empty(),16);
                check(unapproved.status()==WorkingCgmProjection.Status.SOURCE_NOT_APPROVED && unapproved.graph().isEmpty(),"No chart from unapproved history");
                check(project(store,"chart",Optional.of(wrong),16).graph().isEmpty(),"Changed signer excluded");
                check(project(store,"foreign",Optional.of(exact),16).graph().isEmpty(),"Foreign owner excluded");
                var bounded=project(store,"chart",Optional.of(exact),2);
                check(bounded.status()==WorkingCgmProjection.Status.WINDOW_TOO_DENSE && bounded.graph().isEmpty(),"No chart cut through a conflicting timestamp");
                var r=project(store,"chart",Optional.of(exact),6);
                var chart=r.graph().orElseThrow();
                check(r.status()==WorkingCgmProjection.Status.LOCAL_ROWS && !chart.historyProven(),"Local rows never prove completeness");
                check(chart.segments().stream().map(java.util.List::size).toList().equals(java.util.List.of(2,1,1)),"Split missing and conflicting intervals");
                check(chart.gaps().get(0).reason().equals("MISSING_INTERVAL")
                    && chart.gaps().get(1).reason().equals("TIMESTAMP_CONFLICT"),"Different gap reasons");
                check(chart.segments().get(0).get(0).mmolL().compareTo(new BigDecimal("6"))==0
                    && chart.segments().get(0).get(1).mmolL().equals(new BigDecimal("6.25")),"Existing versioned conversion only once");
                check(chart.latest().measured().equals(Instant.ofEpochMilli(6500))
                    && chart.latest().freshness()==CgmIntake.Freshness.STALE,"Late arrival not mistaken for freshness");
                check(store.window("chart",exact,1000,2000,2).samples().get(0).raw().equals(new BigDecimal("108")),"Original value not rewritten");
                var atCap=new java.util.ArrayList<WorkingCgmStore.Sample>();
                for(int n=0;n<256;n++)atCap.add(row("cap-"+n,"6",mmol,1000+10*n));
                check(store.rememberBatch("cap",exact,atCap).inserted()==256,"Test batch at real cap");
                var exactCap=project(store,"cap",Optional.of(exact),256);
                check(exactCap.status()==WorkingCgmProjection.Status.LOCAL_ROWS
                    && exactCap.graph().orElseThrow().segments().stream().mapToInt(java.util.List::size).sum()==256,
                    "Exactly 256 rows are rendered without claiming upstream coverage");
                store.remember("cap",exact,row("cap-overflow","7",mmol,3550));
                var overCap=project(store,"cap",Optional.of(exact),256);
                check(overCap.status()==WorkingCgmProjection.Status.WINDOW_TOO_DENSE && overCap.graph().isEmpty(),
                    "257th row including a cut timestamp suppresses the entire graph");
            }
            result.putString("result","PASS");
            result.putString("detail","SQLite to graph: exact scope and units, half-open window, gaps and stale report, 256 exact; 257 no chart after truncation or without independent history approval");
            finish(Activity.RESULT_OK,result);
        }catch(Exception|AssertionError e){
            result.putString("result","FAIL");result.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
