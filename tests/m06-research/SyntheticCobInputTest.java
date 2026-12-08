import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.research.cob.SyntheticResidual;
import org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual;
import org.glukopapa.v4.lite.research.cob.SyntheticCobContract;
import org.glukopapa.v4.lite.research.cob.SyntheticParameterBinding;
import org.glukopapa.v4.lite.research.calc.SyntheticCalcContract;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

final class SyntheticCobInputTest {
    static final Instant T = Instant.parse("2000-01-01T00:00:00Z");
    static final Instant END = T.plusSeconds(8);
    static final String D = "d".repeat(64);
    static final String V = "fixture-cob";
    static final Snapshot S = new Snapshot(Scope.FIXTURE,"qa-cob",2,7,3,D,T);
    static final SyntheticSnapshotResidual.Cut CUT = new SyntheticSnapshotResidual.Cut("qa-cob",D,7,2,3,T,END,10,14);
    static final SyntheticSnapshotResidual.Row ROW = row(BigDecimal.TEN);
    static int checked;

    static SyntheticSnapshotResidual.Row row(BigDecimal amount) {
        return new SyntheticSnapshotResidual.Row("fx-meal","fx-row",1,13,amount,V);
    }
    static SyntheticSnapshotResidual.Expected fixture(SyntheticResidual.Shape shape, List<SyntheticSnapshotResidual.Row> rows,
                                                        boolean complete) {
        int high = shape == SyntheticResidual.Shape.POINT ? 250000 : 750000;
        var curve = new SyntheticResidual.Curve(V,shape,List.of(new SyntheticResidual.Band(250000,high),new SyntheticResidual.Band(0,0)));
        return new SyntheticSnapshotResidual.Expected(CUT,curve,rows,complete);
    }
    static SyntheticSnapshotResidual.Submitted offer(SyntheticSnapshotResidual.Row... rows) {
        return new SyntheticSnapshotResidual.Submitted(CUT,List.of(rows));
    }
    static SyntheticCobInput.Pin pin(Snapshot snap, SyntheticResidual.Shape shape, List<SyntheticSnapshotResidual.Row> rows,
                                     boolean complete, String evidence) {
        return new SyntheticCobInput.Pin(snap,fixture(shape,rows,complete),evidence);
    }
    static Decision metadataGate(SyntheticCalcContract.TaggedInput cob, Shape expected) {
        // Internal metadata check alone is not the typed M06 admission path.
        // Generic TEST compatibility token, not an M05 output or evidence of IOB implementation.
        var unrelatedIob = new ResultStamp.Metadata(ResultStamp.Model.IOB,ResultStamp.Scope.TEST,ResultStamp.Status.MODEL_ESTIMATE,
                S.fixtureId(),"fixture-iob",D,S.revision(),S.epoch(),S.settingsRevision(),T.toString(),END.toString(),"iob");
        var pins = List.of(new Pin(Role.MEAL,"meal",null,Shape.PREPARED),new Pin(Role.CGM,"sensor",null,Shape.PREPARED),
                new Pin(Role.SETTINGS,"settings",null,Shape.PREPARED),new Pin(Role.COB,"cob",V,expected),
                new Pin(Role.IOB,"iob","fixture-iob",Shape.POINT));
        return check(new Expected(S,T,END, pins),List.of(new Input(Role.MEAL,S,Shape.PREPARED,State.READY,"meal",END,null),
                new Input(Role.CGM,S,Shape.PREPARED,State.READY,"sensor",END,null),
                new Input(Role.SETTINGS,S,Shape.PREPARED,State.READY,"settings",END,null),cob.input(),
                new Input(Role.IOB,S,Shape.POINT,State.READY,"iob",END,unrelatedIob)));
    }
    static void want(boolean truth,String label) {
        if (!truth) throw new AssertionError(label);
        checked++;
    }
    static void boundTimeline(){
        var provenance=new SyntheticCobContract.ParameterPin(V,"parameters-v2",SyntheticResidual.Shape.RANGE);
        var row=new SyntheticSnapshotResidual.Row("fx-meal","fx-row",2,13,BigDecimal.TEN,provenance.parameterVersion());
        var reference=new SyntheticCobContract.Reference(provenance,fixture(SyntheticResidual.Shape.RANGE,List.of(row),true));
        var legs=List.of(new SyntheticParameterBinding.Segment(10,12,"parameters-v1"),
            new SyntheticParameterBinding.Segment(12,14,provenance.parameterVersion()));
        var coverage=new SyntheticParameterBinding.Coverage(CUT,true,legs);
        var pin=new SyntheticCobInput.BoundPin(S,reference,coverage,"cob");
        var submitted=new SyntheticCobContract.Submission(provenance,offer(row));
        var accepted=SyntheticCobInput.prepareBound(pin,submitted,T).orElseThrow();
        want(accepted.unit()==SyntheticCalcContract.Unit.FIXTURE_UNITLESS&&accepted.input().shape()==Shape.RANGE,
            "binding preserves model shape and unitless origin");
        var revised=new SyntheticSnapshotResidual.Row(row.factId(),row.rowId(),1,row.tick(),row.amount(),row.parameterVersion());
        want(SyntheticCobInput.prepareBound(pin,new SyntheticCobContract.Submission(provenance,offer(revised)),T).isEmpty(),
            "prior fact version cannot cross into M06");
        want(SyntheticCobInput.prepareBound(new SyntheticCobInput.BoundPin(S,reference,
            new SyntheticParameterBinding.Coverage(CUT,false,legs),"cob"),submitted,T).isEmpty(),"no coverage means no input");
        want(SyntheticCobInput.prepareBound(pin,submitted,END).isEmpty(),"expired bound input not forwarded");
        var unknown=new SyntheticSnapshotResidual.Row(row.factId(),row.rowId(),row.recordVersion(),
            row.tick(),null,row.parameterVersion());
        var unknownRef=new SyntheticCobContract.Reference(provenance,fixture(SyntheticResidual.Shape.RANGE,List.of(unknown),true));
        want(SyntheticCobInput.prepareBound(new SyntheticCobInput.BoundPin(S,unknownRef,coverage,"cob"),
            new SyntheticCobContract.Submission(provenance,offer(unknown)),T).isEmpty(),"unknown row cannot produce a tagged input");
        want(typedGate(accepted).reason()==SyntheticCalcContract.Reason.UNIT,
            "M06 will not call unitless fixture COB grams");
    }
    static SyntheticCalcContract.Outcome typedGate(SyntheticCalcContract.TaggedInput cob){
        var expected=new Expected(S,T,END,List.of());
        var tags=List.of(
            new SyntheticCalcContract.TaggedInput(new Input(Role.MEAL,S,Shape.PREPARED,State.READY,"meal",END,null),
                SyntheticCalcContract.Unit.CARBOHYDRATE_GRAMS),
            new SyntheticCalcContract.TaggedInput(new Input(Role.CGM,S,Shape.PREPARED,State.READY,"sensor",END,null),
                SyntheticCalcContract.Unit.GLUCOSE_MMOL_L),
            new SyntheticCalcContract.TaggedInput(new Input(Role.SETTINGS,S,Shape.PREPARED,State.READY,"settings",END,null),
                SyntheticCalcContract.Unit.SETTINGS_VERSION),
            cob,
            new SyntheticCalcContract.TaggedInput(new Input(Role.IOB,S,Shape.POINT,State.UNKNOWN,"iob",END,null),
                SyntheticCalcContract.Unit.INSULIN_UNITS));
        return SyntheticCalcContract.assess(expected,tags);
    }

    public static void main(String[] args) {
        var rangePin = pin(S,SyntheticResidual.Shape.RANGE,List.of(ROW),true,"cob");
        var pointPin = pin(S,SyntheticResidual.Shape.POINT,List.of(ROW),true,"cob");
        var range = SyntheticCobInput.prepare(rangePin,offer(ROW),T).orElseThrow();
        var point = SyntheticCobInput.prepare(pointPin,offer(ROW),T).orElseThrow();
        want(range.input().shape()==Shape.RANGE && range.input().model().scope()==ResultStamp.Scope.TEST
                && metadataGate(range,Shape.RANGE)==Decision.READY_FOR_FIXTURE,"verified RANGE");
        want(point.input().shape()==Shape.POINT && metadataGate(point,Shape.POINT)==Decision.READY_FOR_FIXTURE,"verified POINT");
        want(metadataGate(range,Shape.POINT)==Decision.REFUSE_SHAPE && metadataGate(point,Shape.RANGE)==Decision.REFUSE_SHAPE,"no shape coercion");
        for(var produced:List.of(point,range)){
            want(produced.unit()==SyntheticCalcContract.Unit.FIXTURE_UNITLESS
                    && typedGate(produced).reason()==SyntheticCalcContract.Reason.UNIT,
                    "legacy input retains the unit tag and cannot enter the typed gate as grams");
        }
        var empty = pin(S,SyntheticResidual.Shape.RANGE,List.of(),true,"cob");
        want(SyntheticCobInput.prepare(empty,offer(),T).orElseThrow().input().shape()==Shape.RANGE,"known zero preserves declared RANGE");
        var missing = row(null);
        want(SyntheticCobInput.prepare(pin(S,SyntheticResidual.Shape.RANGE,List.of(missing),true,"cob"),offer(missing),T).isEmpty(),"UNKNOWN is not a ready value");
        want(SyntheticCobInput.prepare(pin(S,SyntheticResidual.Shape.RANGE,List.of(),false,"cob"),offer(),T).isEmpty(),"incomplete is not known zero");
        want(SyntheticCobInput.prepare(rangePin,offer(row(BigDecimal.ONE)),T).isEmpty(),"offered row differs");
        var badOffer = new SyntheticSnapshotResidual.Cut("qa-cob",D,8,2,3,T,END,10,14);
        want(SyntheticCobInput.prepare(rangePin,new SyntheticSnapshotResidual.Submitted(badOffer,List.of(ROW)),T).isEmpty(),"offered cut mismatch");
        var wrongS = new Snapshot(Scope.FIXTURE,"qa-cob",4,7,3,D,T);
        want(SyntheticCobInput.prepare(pin(wrongS,SyntheticResidual.Shape.RANGE,List.of(ROW),true,"cob"),offer(ROW),T).isEmpty(),"independent cut/snapshot mismatch");
        var work = new Snapshot(Scope.WORK,"qa-cob",2,7,3,D,T);
        want(SyntheticCobInput.prepare(pin(work,SyntheticResidual.Shape.RANGE,List.of(ROW),true,"cob"),offer(ROW),T).isEmpty(),"WORK denied");
        want(SyntheticCobInput.prepare(rangePin,offer(ROW),END).isEmpty(),"expiry is exclusive");
        var alternate = SyntheticCobInput.prepare(pin(S,SyntheticResidual.Shape.RANGE,List.of(ROW),true,"alternate"),offer(ROW),T).orElseThrow();
        want(metadataGate(alternate,Shape.RANGE)==Decision.REFUSE_EVIDENCE,"M06 retains separate evidence pin");
        boundTimeline();
        System.out.println("PASS "+checked+" synthetic COB producer-to-gate cases (no values exported)");
    }
}
