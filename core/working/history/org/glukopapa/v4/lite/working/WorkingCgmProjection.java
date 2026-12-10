package org.glukopapa.v4.lite.working;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.chart.CgmChart;

/**
 * Read-only bridge. The caller must supply independent approval for the exact pinned source
 * AND its history contract. A stored row, successful display probe or installed signer is not
 * that approval. There is intentionally no caller or runtime approval provider yet.
 */
final class WorkingCgmProjection {
    enum Status { SOURCE_NOT_APPROVED, NO_LOCAL_ROWS, LOCAL_ROWS_UNUSABLE, WINDOW_TOO_DENSE, LOCAL_ROWS }
    record Request(String profile, Optional<WorkingCgmStore.Source> source, Instant start, Instant end) {
        Request {
            Objects.requireNonNull(source);
            if(profile==null || !profile.matches("[A-Za-z0-9_.:-]{1,128}") || start==null || end==null || !start.isBefore(end))
                throw new IllegalArgumentException("Invalid CGM history scope");
        }
    }
    // Counts only: no time, value or last sample is exposed for an unusable window.
    record QualityCounts(int missing,int conflicting,int unusable) {
        private static final QualityCounts NONE=new QualityCounts(0,0,0);
        QualityCounts {
            if(missing<0 || conflicting<0 || unusable<0)throw new IllegalArgumentException("Negative quality count");
        }
        static QualityCounts from(CgmChart.Graph graph){
            int missing=0,conflicting=0,unusable=0;
            for(var gap:graph.gaps())switch(gap.reason()){
                case "MISSING_INTERVAL" -> missing++;
                case "TIMESTAMP_CONFLICT" -> conflicting++;
                default -> unusable++;
            }
            return new QualityCounts(missing,conflicting,unusable);
        }
    }
    record Result(Status status, Optional<CgmChart.Graph> graph, Request request,QualityCounts qualityCounts) {
        Result(Status status,Optional<CgmChart.Graph> graph,Request request){
            this(status,graph,request,graph.map(QualityCounts::from).orElse(QualityCounts.NONE));
        }
        Result {
            Objects.requireNonNull(status);Objects.requireNonNull(graph);
            Objects.requireNonNull(request);Objects.requireNonNull(qualityCounts);
            if((status==Status.LOCAL_ROWS)!=graph.isPresent()
                || (status==Status.LOCAL_ROWS_UNUSABLE
                    ?qualityCounts.missing()!=0 || (qualityCounts.conflicting()==0 && qualityCounts.unusable()==0)
                    :!qualityCounts.equals(graph.map(QualityCounts::from).orElse(QualityCounts.NONE))))
                throw new IllegalArgumentException("Invalid CGM history result");
        }
    }
    private WorkingCgmProjection(){}

    static Result read(WorkingCgmStore store,String profile,Optional<WorkingCgmStore.Source> approvedHistory,
                       Instant start,Instant end,Instant now,Duration gap,Duration maxAge,int rowLimit) {
        Objects.requireNonNull(store);Objects.requireNonNull(approvedHistory);
        Objects.requireNonNull(start);Objects.requireNonNull(end);Objects.requireNonNull(now);
        if(profile==null || !profile.matches("[A-Za-z0-9_.:-]{1,128}") || start.toEpochMilli()<=0
            || start.getNano()%1_000_000!=0 || end.getNano()%1_000_000!=0 || !start.isBefore(end) || end.isAfter(now)
            || rowLimit<1 || rowLimit>WorkingCgmStore.MAX_ROWS || gap==null || gap.isNegative() || gap.isZero()
            || maxAge==null || maxAge.isNegative() || maxAge.isZero())
            throw new IllegalArgumentException("Invalid chart window");
        var request=new Request(profile,approvedHistory,start,end);
        if(approvedHistory.isEmpty())return empty(Status.SOURCE_NOT_APPROVED,request);
        var window=store.window(profile,approvedHistory.orElseThrow(),start.toEpochMilli(),end.toEpochMilli(),rowLimit);
        // A LIMIT boundary can cut a conflicting timestamp in half. Do not graph any partial window.
        if(window.truncated())return empty(Status.WINDOW_TOO_DENSE,request);
        var rows=window.samples();
        if(rows.isEmpty())return empty(Status.NO_LOCAL_ROWS,request);
        var source=new CgmIntake.Source(profile,"approved-local-history",true);
        var intake=new CgmIntake(Duration.ZERO);
        var readings=new ArrayList<CgmIntake.Reading>(rows.size());
        for(var row:rows){
            var unit=switch(row.unit()){
                case MG_DL -> CgmIntake.Unit.MG_DL;
                case MMOL_L -> CgmIntake.Unit.MMOL_L;
            };
            readings.add(intake.normalize(source,new CgmIntake.Raw(row.event(),row.raw(),unit,
                Instant.ofEpochMilli(row.measuredMs()),null),Instant.ofEpochMilli(row.receivedMs())));
        }
        var graph=CgmChart.project(profile,source.id(),start,end,now,gap,maxAge,readings);
        // Retain the difference between no local data and a window containing only unusable samples.
        if(graph.segments().isEmpty())return new Result(Status.LOCAL_ROWS_UNUSABLE,Optional.empty(),request,
            QualityCounts.from(graph));
        return new Result(Status.LOCAL_ROWS,Optional.of(graph),request);
    }
    private static Result empty(Status status,Request request){return new Result(status,Optional.empty(),request);}
}
