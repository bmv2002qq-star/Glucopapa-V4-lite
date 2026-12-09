package org.glukopapa.v4.lite.research.join;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.contract.ResultStamp;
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
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate.Pin;
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate.Shape;
import org.glukopapa.v4.lite.research.calc.SyntheticInputGate.Input;

public final class JoinedFixtureTest {
    private JoinedFixtureTest() {}
    private static final Instant T=Instant.parse("2000-01-01T00:00:00Z");
    private static final String PARAM="qa-parameters";
    private static final String IOB="fixture-exponential-iob-v1";
    private static Cut cut(int id){
        return new Cut("FIXTURE","qa-joint-"+id,2,20+id,7,"%064x".formatted(id),T.plusSeconds(id),T.plusSeconds(id+10));
    }
    private static SyntheticInputGate.Snapshot inputCut(Cut c){
        return new SyntheticInputGate.Snapshot(SyntheticInputGate.Scope.FIXTURE,c.id(),c.epoch(),c.revision(),c.settings(),c.digest(),c.at());
    }
    static List<TaggedInput> base(Cut c){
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
    private static final String COB_EVIDENCE="numeric-cob-test";
    private static final String IOB_EVIDENCE="numeric-iob-test";

    private static Input modelInput(Signal signal) {
        boolean cob=signal.role()==Role.COB;
        var cut=signal.cut();
        var evidence=cob?COB_EVIDENCE:IOB_EVIDENCE;
        var metadata=new ResultStamp.Metadata(cob?ResultStamp.Model.COB:ResultStamp.Model.IOB,
            ResultStamp.Scope.TEST,ResultStamp.Status.MODEL_ESTIMATE,cut.id(),signal.source(),
            cut.digest(),cut.revision(),cut.epoch(),cut.settings(),cut.at().toString(),cut.end().toString(),evidence);
        // Numerical quantities and fixture units deliberately do not cross the M06 metadata seam.
        return new Input(cob?SyntheticInputGate.Role.COB:SyntheticInputGate.Role.IOB,
            inputCut(cut),cob?Shape.RANGE:Shape.POINT,SyntheticInputGate.State.READY,evidence,cut.end(),metadata);
    }
    private static SyntheticInputGate.Expected m06Expected(Cut cut,boolean loop,Instant now) {
        return new SyntheticInputGate.Expected(inputCut(cut),now,cut.end(),List.of(
            new Pin(SyntheticInputGate.Role.MEAL,"meal",null,Shape.PREPARED),
            new Pin(SyntheticInputGate.Role.CGM,"cgm",null,Shape.PREPARED),
            new Pin(SyntheticInputGate.Role.SETTINGS,"settings",null,Shape.PREPARED),
            new Pin(SyntheticInputGate.Role.COB,COB_EVIDENCE,
                "fixture-cob-"+(loop?"LOOP_STATIC":"GAMMA"),Shape.RANGE),
            new Pin(SyntheticInputGate.Role.IOB,IOB_EVIDENCE,IOB,Shape.POINT)));
    }
    private static Unit preparedUnit(SyntheticInputGate.Role role) {
        return switch(role) {
            case MEAL -> Unit.CARBOHYDRATE_GRAMS;
            case CGM -> Unit.GLUCOSE_MMOL_L;
            case SETTINGS -> Unit.SETTINGS_VERSION;
            default -> null;
        };
    }
    static String gate(Cut expected,boolean loop,List<TaggedInput> base,Signal cob,Signal iob,Instant now){
        if(!"FIXTURE".equals(expected.scope()))return "SCOPE";
        if(now.isBefore(expected.at())||!now.isBefore(expected.end()))return "STALE";
        if(cob==null||iob==null||base.size()!=3)return "MISSING";
        if(!expected.equals(cob.cut())||!expected.equals(iob.cut()))return "CUT";
        if(cob.role()!=Role.COB||iob.role()!=Role.IOB||cob.unit()!=Units.FIXTURE_GRAMS||iob.unit()!=Units.FIXTURE_QUANTA||
           !cob.source().equals("fixture-cob-"+(loop?"LOOP_STATIC":"GAMMA"))||!iob.source().equals(IOB)||
           !cob.parameters().equals(PARAM)||!iob.parameters().equals(PARAM))return "CONTRACT";
        if(!finite(cob.low())||!finite(cob.center())||!finite(cob.high())||cob.low()>cob.center()||cob.center()>cob.high()||
           !finite(iob.center())||iob.low()!=null||iob.high()!=null)return "SHAPE";
        var prepared=new ArrayList<Input>(5);
        for(var item:base) {
            if(item==null||item.input()==null||item.input().role()==null)return "PREPARED";
            var unit=preparedUnit(item.input().role());
            if(unit==null||unit!=item.unit())return "PREPARED";
            prepared.add(item.input());
        }
        prepared.add(modelInput(cob));
        prepared.add(modelInput(iob));
        return SyntheticInputGate.check(m06Expected(expected,loop,now),prepared)==SyntheticInputGate.Decision.READY_FOR_FIXTURE
            ? "SYNTHETIC_INPUTS_MATCH_NO_CALCULATION" : "PREPARED";
    }
    private static boolean finite(Double d){return d!=null&&Double.isFinite(d)&&d>=0;}
    private static void expect(String outcome,String expected){
        if(!outcome.equals(expected))throw new AssertionError(outcome+" != "+expected);
    }
    private static void checkM06UnitBoundary(Cut c,boolean loop,List<TaggedInput> base,Signal cob,Signal iob){
        var fixtureOnly=new ArrayList<>(base);
        fixtureOnly.add(new TaggedInput(modelInput(cob),Unit.FIXTURE_UNITLESS));
        fixtureOnly.add(new TaggedInput(modelInput(iob),Unit.FIXTURE_UNITLESS));
        var out=SyntheticCalcContract.assess(m06Expected(c,loop,c.at()),fixtureOnly);
        if(out.status()!=SyntheticCalcContract.Status.REFUSED||out.reason()!=SyntheticCalcContract.Reason.UNIT)
            throw new AssertionError("Existing M06 port admitted test units");
    }
    public enum AndroidOutcome { MATCHED_METADATA_ONLY, COB_COVERAGE_ABSENT, IOB_COVERAGE_ABSENT, DIFFERENT_CUT, FAILED }

    /** Closed Android fixture: no external inputs and only a status leaves the producer/gate chain. */
    public static AndroidOutcome fixedAndroidCase(AndroidOutcome scenario) {
        var c=cut(0);
        var t=c.at();
        var inputs=base(c);
        var cob=CobProducer.run(c,scenario!=AndroidOutcome.COB_COVERAGE_ABSENT,true,t);
        var iobCut=scenario==AndroidOutcome.DIFFERENT_CUT?cut(1):c;
        var iob=IobProducer.run(iobCut,scenario!=AndroidOutcome.IOB_COVERAGE_ABSENT,iobCut.at());
        var decision=gate(c,true,inputs,cob,iob,t);
        return switch(scenario) {
            case MATCHED_METADATA_ONLY -> {
                if(!decision.equals("SYNTHETIC_INPUTS_MATCH_NO_CALCULATION"))yield AndroidOutcome.FAILED;
                var tagged=new ArrayList<>(inputs);
                tagged.add(new TaggedInput(modelInput(cob),Unit.FIXTURE_UNITLESS));
                tagged.add(new TaggedInput(modelInput(iob),Unit.FIXTURE_UNITLESS));
                var result=SyntheticCalcContract.assess(m06Expected(c,true,t),tagged);
                yield result.status()==SyntheticCalcContract.Status.REFUSED && result.reason()==SyntheticCalcContract.Reason.UNIT
                    ? scenario : AndroidOutcome.FAILED;
            }
            case COB_COVERAGE_ABSENT -> cob==null && iob!=null && decision.equals("MISSING") ? scenario : AndroidOutcome.FAILED;
            case IOB_COVERAGE_ABSENT -> cob!=null && iob==null && decision.equals("MISSING") ? scenario : AndroidOutcome.FAILED;
            case DIFFERENT_CUT -> cob!=null && iob!=null && decision.equals("CUT") ? scenario : AndroidOutcome.FAILED;
            default -> AndroidOutcome.FAILED;
        };
    }
    public static void main(String[] a){
        for(int n=0;n<24;n++){
            var c=cut(n);boolean loop=n%2==0;var main=base(c);
            var cob=CobProducer.run(c,true,loop,c.at());var iob=IobProducer.run(c,true,c.at());
            expect(gate(c,loop,main,cob,iob,c.at()),
                "SYNTHETIC_INPUTS_MATCH_NO_CALCULATION");
            checkM06UnitBoundary(c,loop,main,cob,iob);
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
        var wrongUnit=List.of(new TaggedInput(base.get(0).input(),Unit.FIXTURE_UNITLESS),base.get(1),base.get(2));
        expect(gate(c,true,wrongUnit,cob,iob,t),"PREPARED");
        var first=base.get(0).input();
        var wrongEvidence=new Input(first.role(),first.snapshot(),first.shape(),first.state(),
            "other-evidence",first.expires(),null);
        expect(gate(c,true,List.of(new TaggedInput(wrongEvidence,base.get(0).unit()),base.get(1),base.get(2)),cob,iob,t),
            "PREPARED");
        expect(gate(c,true,base,cob,iob,c.end()),"STALE");
        expect(gate(c,false,base,cob,iob,t),"CONTRACT");
        expect(gate(c,true,base,cob,new Signal(iob.role(),c,IOB,PARAM,Units.FIXTURE_GRAMS,null,iob.center(),null),t),"CONTRACT");
        expect(gate(c,true,base,new Signal(Role.COB,c,cob.source(),PARAM,Units.FIXTURE_GRAMS,
            cob.high(),cob.center(),cob.low()),iob,t),"SHAPE");
        var work=new Cut("WORK",c.id(),c.epoch(),c.revision(),c.settings(),c.digest(),c.at(),c.end());
        if(CobProducer.run(work,true,true,t)!=null||IobProducer.run(work,true,t)!=null)throw new AssertionError("WORK produced a model");
        expect(gate(work,true,base,cob,iob,t),"SCOPE");
        for(var scenario:List.of(AndroidOutcome.MATCHED_METADATA_ONLY,AndroidOutcome.COB_COVERAGE_ABSENT,
                AndroidOutcome.IOB_COVERAGE_ABSENT,AndroidOutcome.DIFFERENT_CUT)){
            if(fixedAndroidCase(scenario)!=scenario)throw new AssertionError("Fixed Android entry: "+scenario);
        }
        System.out.println("PASS four closed scenarios shared with Android M06 launcher (host invocation)");
        System.out.println("PASS 24 aligned five-input synthetic snapshots through M06 metadata gate from real COB/IOB fixture producers; 14 rejections; 24 M06 public unit-boundary refusals; no calculator output");
    }
}
