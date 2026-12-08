package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.glukopapa.v4.lite.research.cob.SyntheticCobContract.*;
import static org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual.*;

public final class SyntheticCobContractTest {
    private static final Instant CUT_TIME=Instant.parse("2000-01-01T00:00:00Z"),END=CUT_TIME.plusSeconds(10);
    private static final Cut CUT=new Cut("qa-cob-contract","d".repeat(64),9,1,3,CUT_TIME,END,1,9);
    private static final ParameterPin PARAM=new ParameterPin("fixture-range","fixture-parameters",SyntheticResidual.Shape.RANGE);
    private static final SyntheticResidual.Curve CURVE=new SyntheticResidual.Curve(PARAM.modelVersion(),PARAM.shape(),
            List.of(new SyntheticResidual.Band(200_000,700_000),new SyntheticResidual.Band(0,0)));
    private static final Row ROW=new Row("fixture-fact","line",2,8,BigDecimal.TEN,PARAM.parameterVersion());
    private static final Reference BASE=new Reference(PARAM,new Expected(CUT,CURVE,List.of(ROW),true));
    private static final Submission GOOD=new Submission(PARAM,new Submitted(CUT,List.of(ROW)));
    private static Result want(Reference pin,Submission offered,Instant now,Meaning m,Reason r){
        var x=SyntheticCobContract.evaluate(pin,offered,now);
        if(x.meaning()!=m||x.reason()!=r)throw new AssertionError("Expected "+m+" / "+r+", got "+x);
        if(r!=Reason.VERIFIED_FIXTURE&&(x.low()!=null||x.high()!=null))
            throw new AssertionError("Invalid history or expiry gave numbers");
        return x;
    }
    public static void main(String[] args){
        var range=want(BASE,GOOD,CUT_TIME,Meaning.RANGE_FIXTURE,Reason.VERIFIED_FIXTURE);
        if(range.low().compareTo(BigDecimal.valueOf(2))!=0||range.high().compareTo(BigDecimal.valueOf(7))!=0||
                !PARAM.parameterVersion().equals(range.parameterVersion()))throw new AssertionError("Synthetic bounds or parameters changed");
        var point=new ParameterPin("fixture-point","fixture-parameters",SyntheticResidual.Shape.POINT);
        var pointCurve=new SyntheticResidual.Curve(point.modelVersion(),point.shape(),
                List.of(new SyntheticResidual.Band(200_000,200_000),new SyntheticResidual.Band(0,0)));
        var same=want(new Reference(point,new Expected(CUT,pointCurve,List.of(ROW),true)),
                new Submission(point,new Submitted(CUT,List.of(ROW))),CUT_TIME,Meaning.POINT_FIXTURE,Reason.VERIFIED_FIXTURE);
        if(same.low().compareTo(same.high())!=0)throw new AssertionError("Point became a range");
        want(BASE,new Submission(new ParameterPin(PARAM.modelVersion(),"other",PARAM.shape()),GOOD.snapshot()),
                CUT_TIME,Meaning.INVALID,Reason.MISMATCH);
        want(BASE,new Submission(point,GOOD.snapshot()),CUT_TIME,Meaning.INVALID,Reason.MISMATCH);
        want(BASE,new Submission(null,GOOD.snapshot()),CUT_TIME,Meaning.INVALID,Reason.INVALID);
        var wrongRow=new Row(ROW.factId(),ROW.rowId(),ROW.recordVersion(),ROW.tick(),ROW.amount(),PARAM.modelVersion());
        want(BASE,new Submission(PARAM,new Submitted(CUT,List.of(wrongRow))),CUT_TIME,Meaning.INVALID,Reason.INVALID);
        var oldRow=new Row(ROW.factId(),ROW.rowId(),1,ROW.tick(),ROW.amount(),ROW.parameterVersion());
        want(BASE,new Submission(PARAM,new Submitted(CUT,List.of(oldRow))),CUT_TIME,Meaning.INVALID,Reason.MISMATCH);
        want(new Reference(PARAM,new Expected(CUT,CURVE,List.of(ROW),false)),GOOD,CUT_TIME,Meaning.UNKNOWN,Reason.INCOMPLETE);
        var missing=new Row(ROW.factId(),ROW.rowId(),ROW.recordVersion(),ROW.tick(),null,ROW.parameterVersion());
        want(new Reference(PARAM,new Expected(CUT,CURVE,List.of(missing),true)),
                new Submission(PARAM,new Submitted(CUT,List.of(missing))),CUT_TIME,Meaning.UNKNOWN,Reason.UNKNOWN_AMOUNT);
        want(BASE,GOOD,END,Meaning.STALE,Reason.STALE);
        want(BASE,GOOD,CUT_TIME.minusNanos(1),Meaning.STALE,Reason.STALE);
        var foreign=new Cut("real-profile",CUT.digest(),CUT.inputRevision(),CUT.restoreEpoch(),
                CUT.settingsRevision(),CUT.asOf(),CUT.validUntil(),CUT.fromTick(),CUT.asOfTick());
        want(BASE,new Submission(PARAM,new Submitted(foreign,List.of(ROW))),CUT_TIME,Meaning.INVALID,Reason.INVALID);
        want(BASE,new Submission(PARAM,new Submitted(CUT,List.of(ROW,ROW))),CUT_TIME,Meaning.INVALID,Reason.INVALID);
        System.out.println("PASS 13 M04 parameter, fact, result and coverage contract assertions");
    }
}
