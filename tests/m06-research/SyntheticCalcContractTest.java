package org.glukopapa.v4.lite.research.calc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;
import static org.glukopapa.v4.lite.research.calc.SyntheticCalcContract.*;
import org.glukopapa.v4.lite.research.calc.SyntheticCalcContract.Status;

public final class SyntheticCalcContractTest {
    private static final Instant CUT=Instant.parse("2000-01-01T00:00:00Z"),END=CUT.plusSeconds(10);
    private static final Snapshot SNAP=new Snapshot(Scope.FIXTURE,"qa-calc-contract",5,9,2,"d".repeat(64),CUT);
    private static final Expected EXPECTED=new Expected(SNAP,CUT,END,List.of(
        new Pin(Role.MEAL,"meal",null,Shape.PREPARED),new Pin(Role.CGM,"cgm",null,Shape.PREPARED),
        new Pin(Role.SETTINGS,"settings",null,Shape.PREPARED),new Pin(Role.COB,"cob","cob-v1",Shape.RANGE),
        new Pin(Role.IOB,"iob","iob-control-v1",Shape.POINT)));

    private static TaggedInput input(Pin p,Unit u) {
        var type=p.role()==Role.COB?ResultStamp.Model.COB:p.role()==Role.IOB?ResultStamp.Model.IOB:null;
        var meta=type==null?null:new ResultStamp.Metadata(type,ResultStamp.Scope.TEST,ResultStamp.Status.MODEL_ESTIMATE,
            SNAP.fixtureId(),p.modelVersion(),SNAP.inputDigest(),SNAP.revision(),SNAP.epoch(),SNAP.settingsRevision(),
            CUT.toString(),END.toString(),p.evidence());
        return new TaggedInput(new Input(p.role(),SNAP,p.shape(),State.READY,p.evidence(),END,meta),u);
    }
    private static final List<TaggedInput> GOOD=List.of(input(EXPECTED.pins().get(0),Unit.CARBOHYDRATE_GRAMS),
        input(EXPECTED.pins().get(1),Unit.GLUCOSE_MMOL_L),input(EXPECTED.pins().get(2),Unit.SETTINGS_VERSION),
        input(EXPECTED.pins().get(3),Unit.CARBOHYDRATE_GRAMS),input(EXPECTED.pins().get(4),Unit.INSULIN_UNITS));
    private static List<TaggedInput> replace(int i,TaggedInput x){
        var list=new ArrayList<>(GOOD);list.set(i,x);return list;
    }
    private static List<TaggedInput> unit(int i, Unit u){return replace(i,new TaggedInput(GOOD.get(i).input(),u));}
    private static void checkOutcome(Expected e,List<TaggedInput> input,Status s,Reason r){
        var actual=assess(e,input);
        if(!actual.equals(new Outcome(s,r)))throw new AssertionError("Expected "+s+"/"+r+", got "+actual);
    }
    public static void main(String[] args){
        checkOutcome(EXPECTED,GOOD,Status.FIXTURE_INPUTS_MATCH,Reason.NO_ENGINE);
        checkOutcome(EXPECTED,GOOD.subList(0,4),Status.UNKNOWN,Reason.MISSING);
        checkOutcome(EXPECTED,replace(1,GOOD.get(0)),Status.REFUSED,Reason.DUPLICATE);
        checkOutcome(EXPECTED,unit(0,Unit.INSULIN_UNITS),Status.REFUSED,Reason.UNIT);
        checkOutcome(EXPECTED,unit(1,Unit.GLUCOSE_MG_DL),Status.REFUSED,Reason.UNIT);
        checkOutcome(EXPECTED,unit(2,Unit.FIXTURE_UNITLESS),Status.REFUSED,Reason.UNIT);
        checkOutcome(EXPECTED,unit(3,Unit.FIXTURE_UNITLESS),Status.REFUSED,Reason.UNIT);
        checkOutcome(EXPECTED,unit(4,Unit.CARBOHYDRATE_GRAMS),Status.REFUSED,Reason.UNIT);
        checkOutcome(EXPECTED,unit(4,null),Status.REFUSED,Reason.UNIT);
        var i=GOOD.get(4).input();
        checkOutcome(EXPECTED,replace(4,new TaggedInput(new Input(i.role(),i.snapshot(),i.shape(),State.UNKNOWN,
                i.evidence(),i.expires(),null),GOOD.get(4).unit())),Status.UNKNOWN,Reason.MISSING);
        var work=new Snapshot(Scope.WORK,SNAP.fixtureId(),SNAP.epoch(),SNAP.revision(),
            SNAP.settingsRevision(),SNAP.inputDigest(),SNAP.captured());
        checkOutcome(EXPECTED,replace(4,new TaggedInput(new Input(i.role(),work,i.shape(),i.state(),
                i.evidence(),i.expires(),i.model()),GOOD.get(4).unit())),Status.REFUSED,Reason.SCOPE);
        var other=new Snapshot(Scope.FIXTURE,SNAP.fixtureId(),SNAP.epoch(),SNAP.revision(),
            SNAP.settingsRevision(), "e".repeat(64),SNAP.captured());
        checkOutcome(EXPECTED,replace(4,new TaggedInput(new Input(i.role(),other,i.shape(),i.state(),
                i.evidence(),i.expires(),i.model()),GOOD.get(4).unit())),Status.REFUSED,Reason.SNAPSHOT);
        checkOutcome(new Expected(SNAP,END,END,EXPECTED.pins()),GOOD,Status.STALE,Reason.EXPIRED);
        checkOutcome(EXPECTED,replace(4,new TaggedInput(new Input(i.role(),SNAP,Shape.RANGE,i.state(),
                i.evidence(),i.expires(),i.model()),GOOD.get(4).unit())),Status.REFUSED,Reason.SHAPE);
        checkOutcome(EXPECTED,replace(4,new TaggedInput(new Input(i.role(),SNAP,i.shape(),i.state(),
                "foreign-evidence",i.expires(),i.model()),GOOD.get(4).unit())),Status.REFUSED,Reason.EVIDENCE);
        if(Outcome.class.getRecordComponents().length!=2)throw new AssertionError("Outcome must never contain a numeric payload");
        System.out.println("PASS 16 M06 input roles, units, status and refusal contract assertions");
    }
}
