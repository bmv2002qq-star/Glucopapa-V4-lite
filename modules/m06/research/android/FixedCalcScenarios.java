package org.glukopapa.v4.lite.research.m06;

import java.time.Instant;
import org.glukopapa.v4.lite.research.calc.SyntheticSettingsInput;
import java.util.Optional;
import org.glukopapa.v4.lite.research.calc.SyntheticCobInput;
import org.glukopapa.v4.lite.research.cob.SyntheticResidual;
import org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual;
import org.glukopapa.v4.lite.research.cob.SyntheticCobContract;
import org.glukopapa.v4.lite.research.cob.SyntheticParameterBinding;
import org.glukopapa.v4.lite.research.calc.SyntheticIobAvailability;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;
import org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission;
import java.time.Duration;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.research.calc.SyntheticCgmInput;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.plate.PortionLedger;
import org.glukopapa.v4.lite.research.calc.SyntheticMealInput;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;
import static org.glukopapa.v4.lite.research.calc.SyntheticCalcContract.*;
import org.glukopapa.v4.lite.research.calc.SyntheticCalcContract;

final class FixedCalcScenarios {
    private FixedCalcScenarios(){}
    enum Scenario { MATCHED, WRONG_UNIT, DIFFERENT_SNAPSHOT, REUSED_EVIDENCE, EXPIRED, MEAL_CARBS_UNKNOWN, CGM_SAMPLE_STALE, IOB_HISTORY_ONLY, IOB_HISTORY_INCOMPLETE, COB_UNITLESS, COB_NO_COVERAGE, SETTINGS_PREVIOUS_VERSION, SETTINGS_DRAFT }
    private static final Instant CUT=Instant.parse("2000-01-01T00:00:00Z"),END=CUT.plusSeconds(10);
    private static final Snapshot STAMP=new Snapshot(Scope.FIXTURE,"qa-m06-android",1,4,2,"c".repeat(64),CUT);
    private static final List<Pin> PINS=List.of(new Pin(Role.MEAL,"fixture-meal",null,Shape.PREPARED),
        new Pin(Role.CGM,"fixture-cgm",null,Shape.PREPARED),new Pin(Role.SETTINGS,"fixture-settings",null,Shape.PREPARED),
        new Pin(Role.COB,"fixture-cob","fixture-cob-control",Shape.RANGE),
        new Pin(Role.IOB,"fixture-iob","fixture-iob-control",Shape.POINT));

    private static Unit unit(Role role){
        return switch(role){
            case MEAL,COB->Unit.CARBOHYDRATE_GRAMS;
            case CGM->Unit.GLUCOSE_MMOL_L;
            case IOB->Unit.INSULIN_UNITS;
            case SETTINGS->Unit.SETTINGS_VERSION;
        };
    }
    static final String RESULT_VERSION="M06-INPUT-v6";
    record Report(String version,String scenarioId,long inputRevision,long settingsRevision,Outcome outcome,SyntheticIobAvailability.Reason iobReason){}
    static Report run(Scenario scenario){
        var iob=switch(scenario){
            case IOB_HISTORY_ONLY -> inspectIob(STAMP,true);
            case IOB_HISTORY_INCOMPLETE -> inspectIob(STAMP,false);
            default -> null;
        };
        var result=run(scenario,null,iob);
        return new Report(RESULT_VERSION,scenario.name(),STAMP.revision(),STAMP.settingsRevision(),result,iob);
    }
    static Report missingEach(){
        var results=new ArrayList<Outcome>();
        for(var role:Role.values())results.add(run(Scenario.MATCHED,role,null));
        // No aggregate success if any required input was accepted or rejected for another reason.
        if(results.stream().anyMatch(result->result.status()!=SyntheticCalcContract.Status.UNKNOWN
                || result.reason()!=Reason.MISSING))return null;
        return report("MISSING_EACH",results.get(0));
    }
    private static Report report(String scenarioId,Outcome outcome){
        return new Report(RESULT_VERSION,scenarioId,STAMP.revision(),STAMP.settingsRevision(),outcome,null);
    }
    private static final PortionLedger.Plan COMPLETE=meal("complete",new BigDecimal("8"));
    private static final PortionLedger.Plan INCOMPLETE=meal("incomplete",null);
    private static PortionLedger.Plan meal(String id,BigDecimal liquidCarbs){
        return new PortionLedger.Plan("fixture-"+id,List.of(
            portion("solid",PortionLedger.Unit.G,"12.5",new BigDecimal("32")),
            portion("liquid",PortionLedger.Unit.ML,"50",liquidCarbs)));
    }
    private static PortionLedger.Portion portion(String id,PortionLedger.Unit unit,String amount,BigDecimal carbs){
        var product=new PortionLedger.Product(id,"fixture-v1","synthetic",unit,
            new PortionLedger.Nutrients(carbs,null,null,null));
        return new PortionLedger.Portion(id,product,unit,new BigDecimal(amount));
    }
    private static SyntheticIobAvailability.Reason inspectIob(Snapshot snapshot,boolean complete){
        var stamp=new SyntheticHistory.Stamp(SyntheticHistory.Scope.SYNTHETIC,snapshot.fixtureId(),snapshot.epoch(),
            snapshot.revision(),snapshot.settingsRevision(),CUT.minusSeconds(10),CUT);
        var cut=new SyntheticHistoryAdmission.Cut(stamp,snapshot.inputDigest(),"fixture-iob-control","fixture-v1",END);
        var actual=new SyntheticHistory.Head("fixture-rapid",1,3,CUT.minusSeconds(5),CUT.minusSeconds(4),
            SyntheticHistory.Kind.RAPID,SyntheticHistory.State.CONFIRMED,cut.model(),"fixture-q",BigDecimal.ONE);
        var pinned=new SyntheticHistoryAdmission.Pinned(cut,true,List.of(actual));
        return SyntheticIobAvailability.inspectPinned(snapshot,pinned,
            new SyntheticHistoryAdmission.Offered(cut,complete,List.of(actual)),CUT);
    }
    private static Optional<TaggedInput> inspectCob(Snapshot s,String evidence,boolean complete){
        var cut=new SyntheticSnapshotResidual.Cut(s.fixtureId(),s.inputDigest(),s.revision(),s.epoch(),
            s.settingsRevision(),CUT,END,10,14);
        var params=new SyntheticCobContract.ParameterPin("fixture-cob-control","fixture-v1",SyntheticResidual.Shape.RANGE);
        var row=new SyntheticSnapshotResidual.Row("meal","row",1,13,BigDecimal.TEN,params.parameterVersion());
        var curve=new SyntheticResidual.Curve(params.modelVersion(),params.shape(),
            List.of(new SyntheticResidual.Band(250000,750000),new SyntheticResidual.Band(0,0)));
        var expected=new SyntheticSnapshotResidual.Expected(cut,curve,List.of(row),true);
        var reference=new SyntheticCobContract.Reference(params,expected);
        var coverage=new SyntheticParameterBinding.Coverage(cut,complete,
            List.of(new SyntheticParameterBinding.Segment(10,14,params.parameterVersion())));
        var pin=new SyntheticCobInput.BoundPin(s,reference,coverage,evidence);
        return SyntheticCobInput.prepareBound(pin,new SyntheticCobContract.Submission(params,
            new SyntheticSnapshotResidual.Submitted(cut,List.of(row))),CUT);
    }
    private static Outcome run(Scenario scenario,Role missing,SyntheticIobAvailability.Reason history){
        // Nothing comes from Android, intents, user preferences, or another module.
        var expectedStamp=scenario==Scenario.MEAL_CARBS_UNKNOWN
            ?new Snapshot(Scope.FIXTURE,"qa-m06-meal-incomplete",STAMP.epoch(),STAMP.revision(),
                STAMP.settingsRevision(),"d".repeat(64),CUT):STAMP;
        if(scenario==Scenario.CGM_SAMPLE_STALE||scenario==Scenario.WRONG_UNIT)
            expectedStamp=new Snapshot(Scope.FIXTURE,"qa-m06-"+scenario.name(),STAMP.epoch(),
                STAMP.revision(),STAMP.settingsRevision(),
                (scenario==Scenario.CGM_SAMPLE_STALE?"e":"f").repeat(64),CUT);
        var pins=scenario==Scenario.REUSED_EVIDENCE
            ?PINS.stream().map(pin->pin.role()==Role.CGM
                ?new Pin(pin.role(),"fixture-meal",pin.modelVersion(),pin.shape()):pin).toList()
            :PINS;
        var input=new ArrayList<TaggedInput>();
        for(var pin:pins){
            var role=pin.role();
            if(role==missing||(role==Role.IOB&&history!=null))continue; // A history status is never an IOB value.
            var stamp=role==Role.MEAL&&scenario==Scenario.DIFFERENT_SNAPSHOT
                ?new Snapshot(Scope.FIXTURE,STAMP.fixtureId(),STAMP.epoch(),STAMP.revision()+1,
                    STAMP.settingsRevision(),STAMP.inputDigest(),STAMP.captured()):expectedStamp;
            var unit=unit(role);
            if(role==Role.CGM){
                var source=new CgmIntake.Source(expectedStamp.fixtureId(),"invented-cgm",true);
                var raw=new CgmIntake.Raw("sample",new BigDecimal("7"),
                    scenario==Scenario.WRONG_UNIT?CgmIntake.Unit.MG_DL:CgmIntake.Unit.MMOL_L,
                    CUT.minusSeconds(scenario==Scenario.CGM_SAMPLE_STALE?61:5),null);
                var sourcePin=new SyntheticCgmInput.Pin(expectedStamp,source,raw,CUT,Duration.ofMinutes(1),END,pin.evidence());
                SyntheticCgmInput.prepare(sourcePin,new SyntheticCgmInput.Offered(stamp,source,raw,CUT)).ifPresent(input::add);
                continue;
            }
            if(role==Role.MEAL&&scenario!=Scenario.DIFFERENT_SNAPSHOT){
                var plan=scenario==Scenario.MEAL_CARBS_UNKNOWN?INCOMPLETE:COMPLETE;
                var pinned=new SyntheticMealInput.Pin(expectedStamp,plan,pin.evidence(),END);
                var offered=new SyntheticMealInput.Offered(stamp,plan);
                SyntheticMealInput.prepare(pinned,offered)
                    .ifPresent(prepared->input.add(new TaggedInput(prepared,unit)));
                continue;
            }
            if(role==Role.COB&&(scenario==Scenario.COB_UNITLESS||scenario==Scenario.COB_NO_COVERAGE)){
                inspectCob(expectedStamp,pin.evidence(),scenario==Scenario.COB_UNITLESS).ifPresent(input::add);
                continue;
            }
            if(role==Role.SETTINGS){
                var active=new SyntheticSettingsInput.Version(expectedStamp.fixtureId(),expectedStamp.settingsRevision(),
                    "fixture-policy",SyntheticSettingsInput.Kind.FIXTURE_CONFIRMED,CUT,END);
                var draft=scenario==Scenario.SETTINGS_DRAFT;
                var offered=scenario==Scenario.SETTINGS_PREVIOUS_VERSION||draft
                    ?new SyntheticSettingsInput.Version(active.fixtureId(),active.revision()-(draft?0:1),active.policy(),
                        draft?SyntheticSettingsInput.Kind.FIXTURE_DRAFT:active.kind(),active.starts(),active.ends())
                    :active;
                SyntheticSettingsInput.prepare(new SyntheticSettingsInput.Pin(expectedStamp,active,pin.evidence(),END),
                    new SyntheticSettingsInput.Offered(stamp,offered)).ifPresent(input::add);
                continue;
            }
            var kind=role==Role.COB?ResultStamp.Model.COB:role==Role.IOB?ResultStamp.Model.IOB:null;
            // Control metadata only; no provider, measured values, algorithms, or results from M04/M05.
            var metadata=kind==null?null:new ResultStamp.Metadata(kind,ResultStamp.Scope.TEST,ResultStamp.Status.MODEL_ESTIMATE,
                stamp.fixtureId(),pin.modelVersion(),stamp.inputDigest(),stamp.revision(),stamp.epoch(),
                stamp.settingsRevision(),CUT.toString(),END.toString(),pin.evidence());
            input.add(new TaggedInput(new Input(role,stamp,pin.shape(),State.READY,pin.evidence(),END,metadata),unit));
        }
        return SyntheticCalcContract.assess(new Expected(expectedStamp,scenario==Scenario.EXPIRED?END:CUT,END,pins),input);
    }
}
