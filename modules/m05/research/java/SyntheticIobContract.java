package org.glukopapa.v4.lite.research.iob;

import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.ResultStamp;

/** Host-only M05 status contract. No estimate, numeric field, Android port, or treatment decision. */
public final class SyntheticIobContract {
    private SyntheticIobContract(){}
    public record ModelPin(String version,String parameters){}
    public enum Reason { NO_APPROVED_MODEL, INCOMPLETE_HISTORY, UNKNOWN_INPUT, SNAPSHOT_MISMATCH, STALE_HISTORY, INVALID_INPUT }
    public record Availability(ResultStamp.Status status,Reason reason){}
    private static boolean tag(String s){return s!=null && s.matches("[A-Za-z0-9._-]{1,80}");}

    /** A pin is supplied independently of the offered history. A valid pin describes identity, not approval. */
    public static Availability assess(ModelPin expected, SyntheticHistoryAdmission.Pinned snapshot,
                                      SyntheticHistoryAdmission.Offered offered,Instant now){
        if(expected==null || !tag(expected.version()) || !tag(expected.parameters()) ||
                snapshot==null || snapshot.cut()==null || snapshot.cut().stamp()==null ||
                snapshot.cut().stamp().scope()!=SyntheticHistory.Scope.SYNTHETIC ||
                offered==null || offered.cut()==null || offered.cut().stamp()==null ||
                offered.cut().stamp().scope()!=SyntheticHistory.Scope.SYNTHETIC)
            return new Availability(ResultStamp.Status.INVALID,Reason.INVALID_INPUT);
        var cut=snapshot.cut();
        if(!Objects.equals(expected.version(),cut.model()) || !Objects.equals(expected.parameters(),cut.parameters()))
            return new Availability(ResultStamp.Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        return switch(SyntheticHistoryAdmission.admit(snapshot,offered,now).decision()){
            case INPUTS_ONLY -> new Availability(ResultStamp.Status.UNKNOWN,Reason.NO_APPROVED_MODEL);
            case INCOMPLETE -> new Availability(ResultStamp.Status.UNKNOWN,Reason.INCOMPLETE_HISTORY);
            case UNKNOWN_INPUT -> new Availability(ResultStamp.Status.UNKNOWN,Reason.UNKNOWN_INPUT);
            case MISMATCH -> new Availability(ResultStamp.Status.INVALID,Reason.SNAPSHOT_MISMATCH);
            case STALE -> new Availability(ResultStamp.Status.STALE,Reason.STALE_HISTORY);
            case INVALID -> new Availability(ResultStamp.Status.INVALID,Reason.INVALID_INPUT);
        };
    }
}
