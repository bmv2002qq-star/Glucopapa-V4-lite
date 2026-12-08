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
    private static void blocked(Report report,Reference current,Instant now,Meaning expected,Reason reason){
        var x=SyntheticCobContract.read(report,current,now);
        if(x.meaning()!=expected || x.reason()!=reason || x.low()!=null || x.high()!=null)
            throw new AssertionError("Prior bounds leaked or wrong refusal: "+x);
    }
    private static void reportLifetime(){
        var report=capture(BASE,GOOD,CUT_TIME.plusSeconds(1));
        if(report==null || !"m04-unitless-fixture-v1".equals(report.version()))
            throw new AssertionError("Missing versioned fixture report");
        if(!SyntheticCobContract.read(report,BASE,CUT_TIME.plusSeconds(2)).equals(
                SyntheticCobContract.evaluate(BASE,GOOD,CUT_TIME)))
            throw new AssertionError("Unchanged report recovered different bounds");
        blocked(report,BASE,CUT_TIME,Meaning.STALE,Reason.STALE);
        blocked(report,BASE,END,Meaning.STALE,Reason.STALE);
        for(var current:List.of(
                new Cut(CUT.fixture(),CUT.digest(),10,1,3,CUT_TIME,END,1,9),
                new Cut(CUT.fixture(),CUT.digest(),9,2,3,CUT_TIME,END,1,9),
                new Cut(CUT.fixture(),CUT.digest(),9,1,4,CUT_TIME,END,1,9),
                new Cut(CUT.fixture(),"e".repeat(64),9,1,3,CUT_TIME,END,1,9))){
            blocked(report,new Reference(PARAM,new Expected(current,CURVE,List.of(ROW),true)),
                CUT_TIME.plusSeconds(2),Meaning.INVALID,Reason.MISMATCH);
        }
        var corrected=new Row(ROW.factId(),ROW.rowId(),ROW.recordVersion()+1,ROW.tick(),
                ROW.amount(),ROW.parameterVersion());
        blocked(report,new Reference(PARAM,new Expected(CUT,CURVE,List.of(corrected),true)),
            CUT_TIME.plusSeconds(2),Meaning.INVALID,Reason.MISMATCH);
        blocked(report,new Reference(PARAM,new Expected(CUT,CURVE,List.of(ROW),false)),
            CUT_TIME.plusSeconds(2),Meaning.INVALID,Reason.MISMATCH);
        var changedParameters=new ParameterPin(PARAM.modelVersion(),"replacement",PARAM.shape());
        blocked(report,new Reference(changedParameters,BASE.snapshot()),CUT_TIME.plusSeconds(2),Meaning.INVALID,Reason.MISMATCH);
        var changedCurve=new SyntheticResidual.Curve(PARAM.modelVersion(),PARAM.shape(),
                List.of(new SyntheticResidual.Band(100_000,500_000),new SyntheticResidual.Band(0,0)));
        blocked(report,new Reference(PARAM,new Expected(CUT,changedCurve,List.of(ROW),true)),
            CUT_TIME.plusSeconds(2),Meaning.INVALID,Reason.MISMATCH);
        if(capture(BASE,GOOD,END)!=null ||
                capture(BASE,new Submission(PARAM,new Submitted(CUT,List.of())),CUT_TIME)!=null)
            throw new AssertionError("Expired or mismatched input issued a report");
        System.out.println("PASS M04 versioned unitless report withholds bounds after invalidation");
    }

    public static void main(String[] args){
        reportLifetime();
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
