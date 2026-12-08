package org.glukopapa.v4.lite.research.iobnumeric;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.Kind;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.Head;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.State;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.Stamp;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.Scope;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;
import static org.glukopapa.v4.lite.research.iobnumeric.FixtureIob.*;

final class FixtureIobTest {
    private static final Instant CUT=Instant.parse("2000-01-01T00:00:00Z"),END=CUT.plusSeconds(10);
    private static final Parameters PARAM=new Parameters("qa-parameter",360,75);
    private static final Stamp STAMP=new Stamp(Scope.SYNTHETIC,"qa-iob-numeric",1,4,3,CUT.minusSeconds(360*60),CUT);
    private static final Cut SNAP=new Cut(STAMP,"a".repeat(64),MODEL,PARAM.version(),END);
    private static Head head(String id,long ver,long age,Kind kind,State state,String unit,BigDecimal n){
        var t=CUT.minusSeconds(age);
        return new Head(id,ver,3,t,t,kind,state,MODEL,unit,n);
    }
    private static Result computed(Cut cut,List<Head> rows){
        return estimate(new Pin(new Pinned(cut,true,rows),PARAM),new Offered(cut,true,rows),CUT);
    }
    private static void near(double a,double b){
        if(!Double.isFinite(a)||!Double.isFinite(b)||Math.abs(a-b)>1e-9)
            throw new AssertionError("Fixture disagreement "+a+" vs "+b);
    }
    private static void no(Result r,Reason why){
        if(r.status()!=Status.UNKNOWN||r.reason()!=why||r.remaining()!=null||r.activity()!=null||r.unit()!=null)
            throw new AssertionError(r);
    }
    public static void main(String[] args)throws Exception{
        var rows=Files.readAllLines(Path.of("tests/m05-openaps-reference/vectors.csv"));
        int whole=0,fractional=0,edge=0;
        for(var line:rows.subList(1,rows.size())){
            var s=line.split(",");
            var value=new IobCurve.Kernel(Integer.parseInt(s[1]),Double.parseDouble(s[2])).at(Double.parseDouble(s[3]));
            near(value.remainder(),Double.parseDouble(s[4]));near(value.rate(),Double.parseDouble(s[5]));
            switch(s[0]){
                case "whole" -> whole++;
                case "fractional" -> fractional++;
                case "singularity" -> edge++;
                default -> throw new AssertionError("Unexpected vector");
            }
        }
        if(whole!=144||fractional!=132||edge!=3)throw new AssertionError("Wrong vectors");
        System.out.println("PASS continuous IOB reference: 144 whole minutes, 132 fractional minutes and 3 finite singular-limit cases");
        var a=head("a",3,75,Kind.RAPID,State.CONFIRMED,UNIT,BigDecimal.ONE);
        var b=head("b",1,115,Kind.RAPID,State.CONFIRMED,UNIT,BigDecimal.TEN);
        var b0=head("b",1,115,Kind.BASAL,State.CONFIRMED,"ignored",null);
        var bVoid=head("b",2,115,Kind.RAPID,State.VOIDED,null,null);
        var valid=List.of(a,b);
        var pin=new Pin(new Pinned(SNAP,true,valid),PARAM);
        var aa=computed(SNAP,List.of(a));var bb=computed(SNAP,List.of(b));var both=computed(SNAP,valid);
        if(both.status()!=Status.ESTIMATE||!SNAP.equals(both.cut())||!MODEL.equals(both.model())||
           !PARAM.version().equals(both.parameters())||!UNIT.equals(both.unit()))throw new AssertionError(both);
        near(both.remaining(),aa.remaining()+bb.remaining());near(both.activity(),aa.activity()+bb.activity());
        if(!both.equals(estimate(pin,new Offered(SNAP,true,List.of(b,a)),CUT)))throw new AssertionError("Order-dependent");
        var mixed=computed(SNAP,List.of(a,b0));near(mixed.remaining(),aa.remaining());
        if(mixed.basal()!=SyntheticHistory.BasalDisposition.EXCLUDED_FROM_RAPID)throw new AssertionError(mixed);
        near(computed(SNAP,List.of(a,bVoid)).remaining(),aa.remaining());
        near(computed(SNAP,List.of()).remaining(),0);
        near(computed(SNAP,List.of(b0)).remaining(),0);
        no(estimate(pin,new Offered(SNAP,false,valid),CUT),Reason.INCOMPLETE);
        no(estimate(new Pin(new Pinned(SNAP,false,List.of()),PARAM),new Offered(SNAP,false,List.of()),CUT),Reason.INCOMPLETE);
        var shortStamp=new Stamp(STAMP.scope(),STAMP.profile(),1,4,3,CUT.minusSeconds(360*60-1),CUT);
        var shortCut=new Cut(shortStamp,SNAP.snapshotDigest(),MODEL,PARAM.version(),END);
        no(computed(shortCut,valid),Reason.INCOMPLETE);
        no(estimate(pin,new Offered(SNAP,true,List.of(a)),CUT),Reason.MISMATCH);
        no(estimate(pin,new Offered(SNAP,true,List.of(a,bVoid)),CUT),Reason.MISMATCH);
        no(estimate(pin,new Offered(SNAP,true,List.of(a,a)),CUT),Reason.INVALID);
        no(estimate(pin,new Offered(SNAP,true,valid),END),Reason.STALE);
        no(estimate(new Pin(pin.history(),new Parameters("other-version",360,75)),new Offered(SNAP,true,valid),CUT),Reason.MISMATCH);
        no(estimate(new Pin(pin.history(),new Parameters(PARAM.version(),360,Double.NaN)),new Offered(SNAP,true,valid),CUT),Reason.INVALID);
        var work=new Cut(new Stamp(Scope.WORK,STAMP.profile(),1,4,3,STAMP.from(),CUT),SNAP.snapshotDigest(),MODEL,PARAM.version(),END);
        no(computed(work,valid),Reason.INVALID);
        no(computed(SNAP,List.of(head("wrong",1,10,Kind.RAPID,State.CONFIRMED,"other-unit",BigDecimal.ONE))),Reason.INVALID);
        no(computed(SNAP,List.of(head("unknown",1,10,Kind.RAPID,State.CONFIRMED,UNIT,null))),Reason.UNKNOWN_INPUT);
        no(computed(SNAP,List.of(head("future",1,-1,Kind.RAPID,State.CONFIRMED,UNIT,BigDecimal.ONE))),Reason.INVALID);
        System.out.println("PASS numerical IOB fixture guard: fractional history, basal/correction separation, known zero and 13 no-number refusals");
    }
}
