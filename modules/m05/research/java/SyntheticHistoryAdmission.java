package org.glukopapa.v4.lite.research.iob;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.*;

/** Host TEST admission only. A READY input set is not an IOB value and cannot authorize one. */
public final class SyntheticHistoryAdmission {
    private static final int MAX_HEADS=500;
    private SyntheticHistoryAdmission(){}
    public record Cut(Stamp stamp,String snapshotDigest,String model,String parameters,Instant validUntil){}
    public record Pinned(Cut cut,boolean complete,List<Head> heads){
        public Pinned{heads=bounded(heads);}
    }
    public record Offered(Cut cut,boolean complete,List<Head> heads){
        public Offered{heads=bounded(heads);}
    }
    public enum Decision{INPUTS_ONLY,INVALID,INCOMPLETE,MISMATCH,STALE,UNKNOWN_INPUT}
    public record Admitted(Decision decision,List<Head> heads,BasalDisposition basal){
        public Admitted{heads=List.copyOf(heads);}
    }
    private static List<Head> bounded(List<Head> raw) {
        return raw==null || raw.size()>MAX_HEADS?null:java.util.Collections.unmodifiableList(new ArrayList<>(raw));
    }
    private static Admitted reject(Decision d){return new Admitted(d,List.of(),BasalDisposition.NOT_EVALUATED);}
    private static boolean tag(String s){return s!=null && s.matches("[A-Za-z0-9._-]{1,80}");}
    private static boolean valid(Cut cut){
        if(cut==null || cut.stamp()==null)return false;
        var s=cut.stamp();
        return s.scope()==Scope.SYNTHETIC && s.profile()!=null && s.profile().matches("qa-[A-Za-z0-9._-]{1,77}")
            && s.asOf()!=null && cut.validUntil()!=null && s.asOf().isBefore(cut.validUntil())
            && cut.snapshotDigest()!=null && cut.snapshotDigest().matches("[0-9a-f]{64}")
            && tag(cut.model()) && tag(cut.parameters());
    }
    private static HashMap<String,Head> exactHeads(List<Head> rows){
        if(rows==null)return null;
        var map=new HashMap<String,Head>();
        for(var row:rows)if(row==null || !tag(row.id()) || map.putIfAbsent(row.id(),row)!=null)return null;
        return map;
    }

    static boolean validForReport(Pinned pinned,Instant now){
        return pinned!=null && now!=null && valid(pinned.cut()) && exactHeads(pinned.heads())!=null
            && !now.isBefore(pinned.cut().stamp().asOf()) && now.isBefore(pinned.cut().validUntil());
    }
    static boolean sameInventory(Pinned previous,Pinned current){
        if(previous==null || current==null || !valid(previous.cut()) || !valid(current.cut())
            || previous.complete()!=current.complete() || !previous.cut().equals(current.cut()))return false;
        var prior=exactHeads(previous.heads());
        return prior!=null && prior.equals(exactHeads(current.heads()));
    }

    /** The pinned inventory is supplied by the host fixture, never by the offered packet. */
    public static Admitted admit(Pinned pinned,Offered offered,Instant now){
        if(pinned==null || offered==null || now==null || !valid(pinned.cut()) || !valid(offered.cut()))
            return reject(Decision.INVALID);
        var cut=pinned.cut();
        if(!cut.equals(offered.cut()))return reject(Decision.MISMATCH);
        if(now.isBefore(cut.stamp().asOf()) || !now.isBefore(cut.validUntil()))return reject(Decision.STALE);
        if(!pinned.complete() || !offered.complete())return reject(Decision.INCOMPLETE);
        var a=exactHeads(pinned.heads());
        var b=exactHeads(offered.heads());
        if(a==null || b==null)return reject(Decision.INVALID);
        if(!a.equals(b))return reject(Decision.MISMATCH);
        var selected=SyntheticHistory.select(new Expectation(cut.stamp(),cut.model()),
            new Batch(cut.stamp(),true,pinned.heads()));
        return switch(selected.status()){
            case READY -> new Admitted(Decision.INPUTS_ONLY,selected.eligible(),selected.basal());
            case UNKNOWN_HISTORY -> reject(Decision.INCOMPLETE);
            case UNKNOWN_INPUT -> reject(Decision.UNKNOWN_INPUT);
            case STALE_SNAPSHOT -> reject(Decision.STALE);
            case INVALID -> reject(Decision.INVALID);
        };
    }
}
