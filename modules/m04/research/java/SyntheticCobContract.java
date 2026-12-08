package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.time.Instant;
import static org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual.*;

/** Contract for the unitless host fixture, not a physiological model or APK input. */
public final class SyntheticCobContract {
    private SyntheticCobContract(){}
    public record ParameterPin(String modelVersion,String parameterVersion,SyntheticResidual.Shape shape){}
    public record Reference(ParameterPin parameters,Expected snapshot){}
    public record Submission(ParameterPin parameters,Submitted snapshot){}
    public enum Meaning { POINT_FIXTURE, RANGE_FIXTURE, UNKNOWN, INVALID, STALE }
    public record Result(Meaning meaning,Reason reason,String modelVersion,String parameterVersion,
                         BigDecimal low,BigDecimal high){}
    private static boolean tag(String s){return s!=null&&s.matches("[A-Za-z0-9._-]{1,80}");}
    private static boolean valid(ParameterPin p){
        return p!=null&&tag(p.modelVersion())&&tag(p.parameterVersion())&&p.shape()!=null;
    }
    private static Result none(Meaning m,Reason r){return new Result(m,r,null,null,null,null);}
    public static Result evaluate(Reference reference,Submission offered,Instant now){
        if(reference==null||offered==null||!valid(reference.parameters())||!valid(offered.parameters())
            ||reference.snapshot()==null||reference.snapshot().curve()==null||offered.snapshot()==null)
            return none(Meaning.INVALID,Reason.INVALID);
        var pin=reference.parameters();
        var curve=reference.snapshot().curve();
        if(!pin.equals(offered.parameters())||!pin.modelVersion().equals(curve.version())||pin.shape()!=curve.shape())
            return none(Meaning.INVALID,Reason.MISMATCH);
        var result=evaluateWithParameterVersion(reference.snapshot(),offered.snapshot(),now,pin.parameterVersion());
        return switch(result.reason()){
            case VERIFIED_FIXTURE -> new Result(result.status()==Status.POINT?Meaning.POINT_FIXTURE:Meaning.RANGE_FIXTURE,
                result.reason(),pin.modelVersion(),pin.parameterVersion(),result.low(),result.high());
            case INCOMPLETE,UNKNOWN_AMOUNT -> none(Meaning.UNKNOWN,result.reason());
            case STALE -> none(Meaning.STALE,Reason.STALE);
            case INVALID,MISMATCH -> none(Meaning.INVALID,result.reason());
        };
    }
}
