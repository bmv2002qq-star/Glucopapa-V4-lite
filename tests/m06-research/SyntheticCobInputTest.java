import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.research.cob.SyntheticResidual;
import org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual;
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
    static Decision gate(Input cob, Shape expected) {
        // Generic TEST compatibility token, not an M05 output or evidence of IOB implementation.
        var unrelatedIob = new ResultStamp.Metadata(ResultStamp.Model.IOB,ResultStamp.Scope.TEST,ResultStamp.Status.MODEL_ESTIMATE,
                S.fixtureId(),"fixture-iob",D,S.revision(),S.epoch(),S.settingsRevision(),T.toString(),END.toString(),"iob");
        var pins = List.of(new Pin(Role.MEAL,"meal",null,Shape.PREPARED),new Pin(Role.CGM,"sensor",null,Shape.PREPARED),
                new Pin(Role.SETTINGS,"settings",null,Shape.PREPARED),new Pin(Role.COB,"cob",V,expected),
                new Pin(Role.IOB,"iob","fixture-iob",Shape.POINT));
        return check(new Expected(S,T,END, pins),List.of(new Input(Role.MEAL,S,Shape.PREPARED,State.READY,"meal",END,null),
                new Input(Role.CGM,S,Shape.PREPARED,State.READY,"sensor",END,null),
                new Input(Role.SETTINGS,S,Shape.PREPARED,State.READY,"settings",END,null),cob,
                new Input(Role.IOB,S,Shape.POINT,State.READY,"iob",END,unrelatedIob)));
    }
    static void want(boolean truth,String label) {
        if (!truth) throw new AssertionError(label);
        checked++;
    }
    public static void main(String[] args) {
        var rangePin = pin(S,SyntheticResidual.Shape.RANGE,List.of(ROW),true,"cob");
        var pointPin = pin(S,SyntheticResidual.Shape.POINT,List.of(ROW),true,"cob");
        var range = SyntheticCobInput.prepare(rangePin,offer(ROW),T).orElseThrow();
        var point = SyntheticCobInput.prepare(pointPin,offer(ROW),T).orElseThrow();
        want(range.shape()==Shape.RANGE && range.model().scope()==ResultStamp.Scope.TEST
                && gate(range,Shape.RANGE)==Decision.READY_FOR_FIXTURE,"verified RANGE");
        want(point.shape()==Shape.POINT && gate(point,Shape.POINT)==Decision.READY_FOR_FIXTURE,"verified POINT");
        want(gate(range,Shape.POINT)==Decision.REFUSE_SHAPE && gate(point,Shape.RANGE)==Decision.REFUSE_SHAPE,"no shape coercion");
        var empty = pin(S,SyntheticResidual.Shape.RANGE,List.of(),true,"cob");
        want(SyntheticCobInput.prepare(empty,offer(),T).orElseThrow().shape()==Shape.RANGE,"known zero preserves declared RANGE");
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
        want(gate(alternate,Shape.RANGE)==Decision.REFUSE_EVIDENCE,"M06 retains separate evidence pin");
        System.out.println("PASS "+checked+" synthetic COB producer-to-gate cases (no values exported)");
    }
}
