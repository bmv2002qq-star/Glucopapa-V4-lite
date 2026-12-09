package org.glukopapa.v4.lite.working;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.glukopapa.v4.lite.chart.CgmChart;

/** Read-only bounded timeline. Currently compiled only into isolated history/instrumentation builds.
 * CGM is a separate display source, never an accounting fact or a claim of complete history.
 */
final class WorkingJournalTimeline {
    enum Status { OK, FACTS_UNAVAILABLE, FACT_WINDOW_INCOMPLETE, FACTS_CHANGED, INVALID_PROJECTION }
    enum Lane { LOCAL_CGM, CONFIRMED_MEAL, CONFIRMED_INJECTION }

    record Row(Instant when,Lane lane,String id,Optional<WorkingJournalReader.Fact> fact,
               Optional<CgmChart.Point> localCgm) {
        Row {
            Objects.requireNonNull(when);Objects.requireNonNull(lane);Objects.requireNonNull(id);
            Objects.requireNonNull(fact);Objects.requireNonNull(localCgm);
            if((lane==Lane.LOCAL_CGM)!=localCgm.isPresent() || fact.isPresent()==localCgm.isPresent())
                throw new IllegalArgumentException("Timeline row has mismatched provenance");
        }
    }
    record Result(Status status,Optional<WorkingCgmProjection.Result> cgmProjection,List<Row> rows) {
        Result {
            Objects.requireNonNull(status);Objects.requireNonNull(cgmProjection);
            rows=List.copyOf(rows);
            if((status==Status.OK)!=cgmProjection.isPresent() || status!=Status.OK&&!rows.isEmpty())
                throw new IllegalArgumentException("Timeline scope was not validated");
        }
        Optional<WorkingCgmProjection.Status> cgmStatus(){return cgmProjection.map(WorkingCgmProjection.Result::status);}
    }
    private WorkingJournalTimeline(){}
    private static Result refused(Status status){return new Result(status,Optional.empty(),List.of());}

    static Result read(WorkingJournalReader journal,WorkingJournalReader.ReadScope scope,
                       WorkingJournalReader.Query query,WorkingCgmStore store,
                       Optional<WorkingCgmStore.Source> approvedHistory,Instant observedAt,
                       Duration chartGap,Duration maximumAge,int cgmLimit){
        Objects.requireNonNull(journal);Objects.requireNonNull(scope);Objects.requireNonNull(query);
        var facts=journal.page(scope,query,null);
        if(facts.status()!=WorkingJournalReader.Status.OK)return refused(Status.FACTS_UNAVAILABLE);
        // A chart must never make the first page of a truncated fact window look complete.
        if(facts.next()!=null)return refused(Status.FACT_WINDOW_INCOMPLETE);
        var cgm=WorkingCgmProjection.read(store,scope.profile(),approvedHistory,query.fromInclusive(),
            query.toExclusive(),observedAt,chartGap,maximumAge,cgmLimit);
        var head=journal.changeHead(scope);
        if(head==null || head.revision()!=facts.revision() || head.correctionSequence()!=facts.correctionSequence())
            return refused(Status.FACTS_CHANGED);
        var rows=new ArrayList<Row>();
        var factIds=new HashSet<String>();
        var cgmIds=new HashSet<String>();
        for(var fact:facts.facts()){
            var lane=fact.payload() instanceof WorkingFactPayload.MealFact ? Lane.CONFIRMED_MEAL
                :fact.payload() instanceof WorkingFactPayload.InjectionFact ? Lane.CONFIRMED_INJECTION : null;
            if(lane==null || !inWindow(fact.occurred(),query) || !factIds.add(fact.id()))
                return refused(Status.INVALID_PROJECTION);
            rows.add(new Row(fact.occurred(),lane,fact.id(),Optional.of(fact),Optional.empty()));
        }
        if(cgm.graph().isPresent()){
            for(var segment:cgm.graph().orElseThrow().segments())for(var point:segment){
                if(!inWindow(point.measured(),query) || !cgmIds.add(point.eventId()))
                    return refused(Status.INVALID_PROJECTION);
                rows.add(new Row(point.measured(),Lane.LOCAL_CGM,point.eventId(),Optional.empty(),Optional.of(point)));
            }
        }
        rows.sort(Comparator.comparing(Row::when).thenComparing(Row::lane).thenComparing(Row::id));
        // Keep the graph's independent segments and quality/gap reasons intact for rendering.
        return new Result(Status.OK,Optional.of(cgm),rows);
    }
    private static boolean inWindow(Instant time,WorkingJournalReader.Query query){
        return !time.isBefore(query.fromInclusive()) && time.isBefore(query.toExclusive());
    }
}
