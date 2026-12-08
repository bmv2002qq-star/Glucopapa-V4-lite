package org.glukopapa.v4.lite.research.iobnumeric;

import java.time.Duration;
import java.time.Instant;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory;
import org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;

/** Solely invented histories. Never imported by Android, WORK, the dosing UI or the journal. */
final class FixtureIob {
    private FixtureIob(){}
    static final String MODEL="fixture-exponential-iob-v1";
    static final String UNIT="fixture-q";
    enum Status { ESTIMATE, UNKNOWN }
    enum Reason { VERIFIED_FIXTURE, INVALID, INCOMPLETE, MISMATCH, STALE, UNKNOWN_INPUT }
    record Parameters(String version,int window,double peak) {}
    record Pin(Pinned history,Parameters parameters) {}
    record Result(Status status,Reason reason,Cut cut,String model,String parameters,String unit,
                  Double remaining,Double activity,SyntheticHistory.BasalDisposition basal){}
    private static Result unknown(Reason r){return new Result(Status.UNKNOWN,r,null,null,null,null,null,null,
        SyntheticHistory.BasalDisposition.NOT_EVALUATED);}
    static Result estimate(Pin pin,Offered offered,Instant now){
        if(pin==null||pin.history()==null||pin.parameters()==null||pin.history().cut()==null)
            return unknown(Reason.INVALID);
        var h=pin.history();var c=h.cut();var p=pin.parameters();
        if(!MODEL.equals(c.model())||p.version()==null||!p.version().equals(c.parameters()))
            return unknown(Reason.MISMATCH);
        var input=SyntheticHistoryAdmission.admit(h,offered,now);
        if(input.decision()!=Decision.INPUTS_ONLY)return unknown(Reason.valueOf(input.decision().name()));
        var stamp=c.stamp();
        if(p.window()<300||p.window()>480)return unknown(Reason.INVALID);
        if(Duration.between(stamp.from(),stamp.asOf()).compareTo(Duration.ofMinutes(p.window()))<0)
            return unknown(Reason.INCOMPLETE);
        try{
            var kernel=new IobCurve.Kernel(p.window(),p.peak());
            double left=0,rate=0;
            for(var row:input.heads()){
                var age=Duration.between(row.occurred(),stamp.asOf());
                var shape=kernel.at(age.getSeconds()/60.0+age.getNano()/60_000_000_000.0);
                double q=row.amount().doubleValue();
                left+=q*shape.remainder();rate+=q*shape.rate();
            }
            if(!Double.isFinite(left)||left<0||!Double.isFinite(rate)||rate<0)return unknown(Reason.INVALID);
            return new Result(Status.ESTIMATE,Reason.VERIFIED_FIXTURE,c,MODEL,p.version(),UNIT,left,rate,input.basal());
        }catch(IllegalArgumentException bad){return unknown(Reason.INVALID);}
    }
}
