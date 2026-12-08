package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.research.cob.SyntheticParameterBinding.Status;
import static org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual.*;
import static org.glukopapa.v4.lite.research.cob.SyntheticParameterBinding.*;

public final class SyntheticParameterBindingTest {
    private static final Instant AT=Instant.parse("2000-01-01T00:00:00Z"),END=AT.plusSeconds(12);
    private static final Cut CUT=new Cut("qa-parameter-bind","5".repeat(64),11,3,4,AT,END,1,12);
    private static final SyntheticCobContract.ParameterPin PIN=
        new SyntheticCobContract.ParameterPin("fixture-model","parameters-new",SyntheticResidual.Shape.POINT);
    private static final SyntheticResidual.Curve CURVE=new SyntheticResidual.Curve(PIN.modelVersion(),PIN.shape(),
        List.of(new SyntheticResidual.Band(500_000,500_000),new SyntheticResidual.Band(0,0)));
    private static final Segment A=new Segment(1,10,"parameters-old"),B=new Segment(10,12,PIN.parameterVersion());
    private static final Coverage AUTHORITY=new Coverage(CUT,true,List.of(A,B));
    private static final Row NEW=new Row("f1","r",2,11,BigDecimal.TEN,PIN.parameterVersion());
    private static final Row OLD=new Row("f2","r",1,9,BigDecimal.TEN,"parameters-old");
    private static final Row RETRO=new Row("f2","r",1,9,BigDecimal.TEN,PIN.parameterVersion());

    private static SyntheticCobContract.Reference ref(boolean complete,Row... rows){
        return new SyntheticCobContract.Reference(PIN,new Expected(CUT,CURVE,List.of(rows),complete));
    }
    private static SyntheticCobContract.Submission send(Row... rows){
        return new SyntheticCobContract.Submission(PIN,new Submitted(CUT,List.of(rows)));
    }
    private static void want(Status status,Coverage coverage,SyntheticCobContract.Reference reference,
                             SyntheticCobContract.Submission supplied,Instant now){
        var x=bind(coverage,reference,supplied,now);
        if(x.status()!=status||(x.result()!=null)!=(status==Status.BOUND_FIXTURE))
            throw new AssertionError("Expected "+status+", got "+x);
    }
    public static void main(String[] args){
        want(Status.BOUND_FIXTURE,AUTHORITY,ref(true,NEW),send(NEW),AT);
        want(Status.BOUND_FIXTURE,AUTHORITY,ref(true),send(),AT);
        want(Status.UNKNOWN_COVERAGE,new Coverage(CUT,false,List.of(A,B)),ref(true,NEW),send(NEW),AT);
        want(Status.UNKNOWN_COVERAGE,AUTHORITY,ref(false,NEW),send(NEW),AT);
        want(Status.INVALID_TIMELINE,new Coverage(CUT,true,List.of(new Segment(1,9,"old"),B)),ref(true,NEW),send(NEW),AT);
        want(Status.INVALID_TIMELINE,new Coverage(CUT,true,List.of(new Segment(1,11,"old"),B)),ref(true,NEW),send(NEW),AT);
        want(Status.INVALID_TIMELINE,new Coverage(CUT,true,List.of(A)),ref(true,NEW),send(NEW),AT);
        want(Status.PARAMETER_MISMATCH,AUTHORITY,ref(true,OLD,NEW),send(OLD,NEW),AT);
        want(Status.PARAMETER_MISMATCH,AUTHORITY,ref(true,RETRO),send(RETRO),AT);
        var previous=new Row(NEW.factId(),NEW.rowId(),1,NEW.tick(),NEW.amount(),NEW.parameterVersion());
        want(Status.RESULT_UNAVAILABLE,AUTHORITY,ref(true,NEW),send(previous),AT);
        want(Status.RESULT_UNAVAILABLE,AUTHORITY,ref(true,NEW),send(NEW),END);
        var foreign=new Cut(CUT.fixture(),CUT.digest(),CUT.inputRevision()+1,CUT.restoreEpoch(),CUT.settingsRevision(),
            CUT.asOf(),CUT.validUntil(),CUT.fromTick(),CUT.asOfTick());
        want(Status.SNAPSHOT_MISMATCH,new Coverage(foreign,true,List.of(A,B)),ref(true,NEW),send(NEW),AT);
        System.out.println("PASS 12 M04 parameter-at-fact-time and independent coverage binding assertions");
    }
}
