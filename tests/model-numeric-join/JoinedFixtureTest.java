package org.glukopapa.v4.lite.research.join;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.plate.PortionLedger;
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate;
import org.glukopapa.v4.lite.research.calc.SyntheticCalcContract;
import org.glukopapa.v4.lite.research.calc.SyntheticCalcContract.TaggedInput;
import org.glukopapa.v4.lite.research.calc.SyntheticCalcContract.Unit;
import org.glukopapa.v4.lite.research.calc.SyntheticCgmInput;
import org.glukopapa.v4.lite.research.calc.SyntheticSettingsInput;
import org.glukopapa.v4.lite.research.calc.SyntheticMealInput;
import org.glukopapa.v4.lite.research.cobnumeric.CobProducer;
import org.glukopapa.v4.lite.research.iobnumeric.IobProducer;
import static org.glukopapa.v4.lite.research.join.JoinTypes.*;

final class JoinedFixtureTest {
    private static final Instant T=Instant.parse("2000-01-01T00:00:00Z");
    private static final String PARAM="qa-parameters";
    private static final String IOB="fixture-exponential-iob-v1";
    private static Cut cut(int id){
        return new Cut("FIXTURE","qa-joint-"+id,2,20+id,7,"%064x".formatted(id),T.plusSeconds(id),T.plusSeconds(id+10));
    }
    private static SyntheticInputGate.Snapshot inputCut(Cut c){
        return new SyntheticInputGate.Snapshot(SyntheticInputGate.Scope.FIXTURE,c.id(),c.epoch(),c.revision(),c.settings(),c.digest(),c.at());
    }
    private static List<TaggedInput> base(Cut c){
        var snap=inputCut(c);
        var b=PortionLedger.Unit.G;
        var product=new PortionLedger.Product("fixture","v1","invented",b,
            new PortionLedger.Nutrients(BigDecimal.TEN,null,null,null));
        var plan=new PortionLedger.Plan("qa-plan",List.of(new PortionLedger.Portion("qa-portion",product,b,BigDecimal.TEN)));
        var meal=SyntheticMealInput.prepare(new SyntheticMealInput.Pin(snap,plan,"meal",c.end()),
            new SyntheticMealInput.Offered(snap,plan)).orElseThrow();
        var source=new CgmIntake.Source(c.id(),"invented",true);
        var raw=new CgmIntake.Raw("reading",BigDecimal.valueOf(7),CgmIntake.Unit.MMOL_L,c.at().minusSeconds(3),null);
        var cgm=SyntheticCgmInput.prepare(new SyntheticCgmInput.Pin(snap,source,raw,c.at(),Duration.ofMinutes(1),c.end(),"cgm"),
            new SyntheticCgmInput.Offered(snap,source,raw,c.at())).orElseThrow();
        var meta=new SyntheticSettingsInput.Version(c.id(),c.settings(),"invented-settings",
            SyntheticSettingsInput.Kind.FIXTURE_CONFIRMED,c.at(),c.end());
        var settings=SyntheticSettingsInput.prepare(new SyntheticSettingsInput.Pin(snap,meta,"settings",c.end()),
            new SyntheticSettingsInput.Offered(snap,meta)).orElseThrow();
        return List.of(new TaggedInput(meal,Unit.CARBOHYDRATE_GRAMS),cgm,settings);
    }
    private static String gate(Cut expected,boolean loop,List<TaggedInput> base,Signal cob,Signal iob,Instant now){
        if(!"FIXTURE".equals(expected.scope()))return "SCOPE";
        if(now.isBefore(expected.at())||!now.isBefore(expected.end()))return "STALE";
        if(cob==null||iob==null||base.size()!=3)return "MISSING";
        if(!expected.equals(cob.cut())||!expected.equals(iob.cut()))return "CUT";
        if(cob.role()!=Role.COB||iob.role()!=Role.IOB||cob.unit()!=Units.FIXTURE_GRAMS||iob.unit()!=Units.FIXTURE_QUANTA||
           !cob.source().equals("fixture-cob-"+(loop?"LOOP_STATIC":"GAMMA"))||!iob.source().equals(IOB)||
           !cob.parameters().equals(PARAM)||!iob.parameters().equals(PARAM))return "CONTRACT";
        if(!finite(cob.low())||!finite(cob.center())||!finite(cob.high())||cob.low()>cob.center()||cob.center()>cob.high()||
           !finite(iob.center())||iob.low()!=null||iob.high()!=null)return "SHAPE";
        var required=EnumSet.of(SyntheticInputGate.Role.MEAL,SyntheticInputGate.Role.CGM,SyntheticInputGate.Role.SETTINGS);
        var snap=inputCut(expected);
        for(var input:base){
            var i=input.input();
            if(!required.remove(i.role())||!snap.equals(i.snapshot())||i.state()!=SyntheticInputGate.State.READY||
               i.expires()==null||!now.isBefore(i.expires())||i.expires().isAfter(expected.end()))return "PREPARED";
        }
        if(!required.isEmpty())return "MISSING";
        return "SYNTHETIC_INPUTS_MATCH_NO_CALCULATION";
    }
    private static boolean finite(Double d){return d!=null&&Double.isFinite(d)&&d>=0;}
    private static void expect(String outcome,String expected){
        if(!outcome.equals(expected))throw new AssertionError(outcome+" != "+expected);
    }
    private static void checkM06UnitBoundary(Cut c,List<TaggedInput> base){
        var snap=inputCut(c);
        var fixtureOnly=new ArrayList<>(base);
        for(var role:List.of(SyntheticInputGate.Role.COB,SyntheticInputGate.Role.IOB)){
            var shape=role==SyntheticInputGate.Role.COB?SyntheticInputGate.Shape.RANGE:SyntheticInputGate.Shape.POINT;
            fixtureOnly.add(new TaggedInput(new SyntheticInputGate.Input(role,snap,shape,
                SyntheticInputGate.State.READY,"fixture-numeric",c.end(),null),Unit.FIXTURE_UNITLESS));
        }
        var out=SyntheticCalcContract.assess(new SyntheticInputGate.Expected(snap,c.at(),c.end(),List.of()),fixtureOnly);
        if(out.status()!=SyntheticCalcContract.Status.REFUSED||out.reason()!=SyntheticCalcContract.Reason.UNIT)
            throw new AssertionError("Existing M06 port admitted test units");
    }
    public static void main(String[] a){
        for(int n=0;n<24;n++){
            var c=cut(n);boolean loop=n%2==0;var main=base(c);
            expect(gate(c,loop,main,CobProducer.run(c,true,loop,c.at()),IobProducer.run(c,true,c.at()),c.at()),
                "SYNTHETIC_INPUTS_MATCH_NO_CALCULATION");
            checkM06UnitBoundary(c,main);
        }
        var c=cut(0);var t=c.at();var base=base(c);var cob=CobProducer.run(c,true,true,t);var iob=IobProducer.run(c,true,t);
        expect(gate(c,true,base,CobProducer.run(c,false,true,t),iob,t),"MISSING");
        expect(gate(c,true,base,cob,IobProducer.run(c,false,t),t),"MISSING");
        expect(gate(c,true,base,cob,IobProducer.run(cut(1),true,cut(1).at()),t),"CUT");
        var changed=new Cut(c.scope(),c.id(),c.epoch(),c.revision(),c.settings(),"d".repeat(64),c.at(),c.end());
        expect(gate(c,true,base,CobProducer.run(changed,true,true,t),iob,t),"CUT");
        var settings=new Cut(c.scope(),c.id(),c.epoch(),c.revision(),c.settings()+1,c.digest(),c.at(),c.end());
        expect(gate(c,true,base,cob,IobProducer.run(settings,true,t),t),"CUT");
        expect(gate(c,true,base(cut(1)),cob,iob,t),"PREPARED");
        expect(gate(c,true,Arrays.asList(base.get(0),base.get(0),base.get(2)),cob,iob,t),"PREPARED");
        expect(gate(c,true,base,cob,iob,c.end()),"STALE");
        expect(gate(c,false,base,cob,iob,t),"CONTRACT");
        expect(gate(c,true,base,cob,new Signal(iob.role(),c,IOB,PARAM,Units.FIXTURE_GRAMS,null,iob.center(),null),t),"CONTRACT");
        expect(gate(c,true,base,new Signal(Role.COB,c,cob.source(),PARAM,Units.FIXTURE_GRAMS,
            cob.high(),cob.center(),cob.low()),iob,t),"SHAPE");
        var work=new Cut("WORK",c.id(),c.epoch(),c.revision(),c.settings(),c.digest(),c.at(),c.end());
        if(CobProducer.run(work,true,true,t)!=null||IobProducer.run(work,true,t)!=null)throw new AssertionError("WORK produced a model");
        expect(gate(work,true,base,cob,iob,t),"SCOPE");
        System.out.println("PASS 24 aligned five-input synthetic snapshots from real COB/IOB fixture producers; 12 rejections; 24 M06 public unit-boundary refusals; no calculator output");
    }
}
