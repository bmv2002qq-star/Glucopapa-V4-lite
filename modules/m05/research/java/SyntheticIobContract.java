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
    public static final String REPORT_VERSION="m05-availability-v1";
    /** An in-process synthetic status, not an authority token or numeric IOB. */
    public static final class Report {
        private final String version=REPORT_VERSION;
        private final ModelPin model;
        private final SyntheticHistoryAdmission.Pinned snapshot;
        private final Instant observed;
        private final Availability status;
        private Report(ModelPin model,SyntheticHistoryAdmission.Pinned snapshot,Instant observed,Availability status){
            this.model=model;this.snapshot=snapshot;this.observed=observed;this.status=status;
        }
        public String version(){return version;}
    }
    public static Report capture(ModelPin expected,SyntheticHistoryAdmission.Pinned snapshot,
                                 SyntheticHistoryAdmission.Offered offered,Instant now){
        var result=assess(expected,snapshot,offered,now);
        // An invalid, mismatched or expired packet cannot issue a reusable report.
        if(result.status()!=ResultStamp.Status.UNKNOWN || !SyntheticHistoryAdmission.validForReport(snapshot,now))
            return null;
        return new Report(expected,snapshot,now,result);
    }
    /** Current inventory and model are independently pinned by the test harness. */
    public static Availability read(Report report,ModelPin current,SyntheticHistoryAdmission.Pinned snapshot,Instant now){
        if(report==null || !REPORT_VERSION.equals(report.version) || now==null || current==null || snapshot==null)
            return new Availability(ResultStamp.Status.INVALID,Reason.INVALID_INPUT);
        if(!current.equals(report.model) || !SyntheticHistoryAdmission.sameInventory(report.snapshot,snapshot))
            return new Availability(ResultStamp.Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        if(now.isBefore(report.observed) || !now.isBefore(snapshot.cut().validUntil()))
            return new Availability(ResultStamp.Status.STALE,Reason.STALE_HISTORY);
        return report.status;
    }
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
