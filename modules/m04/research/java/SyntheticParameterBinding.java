package org.glukopapa.v4.lite.research.cob;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import static org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual.*;

/** Host fixture bind step. An independent parameter timeline is not a medical model. */
public final class SyntheticParameterBinding {
    private SyntheticParameterBinding(){}
    public record Segment(long from,long to,String parameterVersion){}
    public record Coverage(Cut cut,boolean proven,List<Segment> timeline) {
        public Coverage {
            timeline=timeline==null||timeline.size()>128?null:
                java.util.Collections.unmodifiableList(new ArrayList<>(timeline));
        }
    }
    public enum Status { BOUND_FIXTURE, UNKNOWN_COVERAGE, INVALID_TIMELINE, SNAPSHOT_MISMATCH, PARAMETER_MISMATCH, RESULT_UNAVAILABLE }
    public record Bound(Status status,SyntheticCobContract.Result result){}
    private static Bound refused(Status why){return new Bound(why,null);}
    private static boolean tag(String s){return s!=null&&s.matches("[A-Za-z0-9._-]{1,80}");}

    public static Bound bind(Coverage authority,SyntheticCobContract.Reference pinned,
                      SyntheticCobContract.Submission offered,Instant now) {
        if(authority==null||pinned==null||pinned.parameters()==null||pinned.snapshot()==null
            ||pinned.snapshot().cut()==null||offered==null||offered.snapshot()==null
            ||!pinned.snapshot().cut().equals(authority.cut())||!pinned.snapshot().cut().equals(offered.snapshot().cut()))
            return refused(Status.SNAPSHOT_MISMATCH);
        var cut=authority.cut();
        if(!authority.proven()||!pinned.snapshot().complete())return refused(Status.UNKNOWN_COVERAGE);
        if(authority.timeline()==null||authority.timeline().isEmpty()||cut.fromTick()>=cut.asOfTick())
            return refused(Status.INVALID_TIMELINE);
        long next=cut.fromTick();
        for(var part:authority.timeline()){
            if(part==null||part.from()!=next||part.to()<=part.from()||part.to()>cut.asOfTick()
                ||!tag(part.parameterVersion()))return refused(Status.INVALID_TIMELINE);
            next=part.to();
        }
        if(next!=cut.asOfTick())return refused(Status.INVALID_TIMELINE);
        // No latest-parameter fallback: independently determine the binding at each fact tick.
        // This fixture evaluates a single selected parameter version; mixed versions stay unavailable.
        var rows=pinned.snapshot().rows();
        if(rows==null)return refused(Status.RESULT_UNAVAILABLE);
        for(var row:rows){
            if(row==null)return refused(Status.RESULT_UNAVAILABLE);
            var effective=authority.timeline().stream().filter(x->row.tick()>=x.from()&&row.tick()<x.to())
                .findFirst().orElse(null);
            if(effective==null||!effective.parameterVersion().equals(row.parameterVersion())
                ||!effective.parameterVersion().equals(pinned.parameters().parameterVersion()))
                return refused(Status.PARAMETER_MISMATCH);
        }
        var result=SyntheticCobContract.evaluate(pinned,offered,now);
        return result.reason()==Reason.VERIFIED_FIXTURE?new Bound(Status.BOUND_FIXTURE,result):
            refused(Status.RESULT_UNAVAILABLE);
    }
}
