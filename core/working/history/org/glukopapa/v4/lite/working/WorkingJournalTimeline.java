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
    enum FoodStatus { REPORTED, NO_CONFIRMED_MEALS, TOO_MANY, UNAVAILABLE }
    record FoodTotals(FoodStatus status,Optional<WorkingJournalReader.Nutrition> reported){
        FoodTotals {
            Objects.requireNonNull(status);Objects.requireNonNull(reported);
            if((status==FoodStatus.REPORTED)!=reported.isPresent()
                || reported.isPresent()&&(reported.get().tooMany() || reported.get().meals()<1))
                throw new IllegalArgumentException("Invalid period food totals");
        }
        static FoodTotals missing(FoodStatus status){return new FoodTotals(status,Optional.empty());}
    }
    record Result(Status status,Optional<WorkingCgmProjection.Result> cgmProjection,List<Row> rows,
                  FoodTotals foodTotals) {
        // The launcher-only canned fixture never reads the ledger and never claims a period total.
        Result(Status status,Optional<WorkingCgmProjection.Result> cgmProjection,List<Row> rows){
            this(status,cgmProjection,rows,FoodTotals.missing(FoodStatus.UNAVAILABLE));
        }
        Result {
            Objects.requireNonNull(status);Objects.requireNonNull(cgmProjection);Objects.requireNonNull(foodTotals);
            rows=List.copyOf(rows);
            if((status==Status.OK)!=cgmProjection.isPresent() || (status!=Status.OK&&(!rows.isEmpty() || foodTotals.status()!=FoodStatus.UNAVAILABLE)))
                throw new IllegalArgumentException("Timeline scope was not validated");
        }
        Optional<WorkingCgmProjection.Status> cgmStatus(){return cgmProjection.map(WorkingCgmProjection.Result::status);}
    }
    static final int MAX_FACT_PAGES=32;
    private static final int MAX_VISIBLE_FACTS=500;
    private static final Comparator<WorkingJournalReader.Fact> FACT_ORDER=
        Comparator.comparing(WorkingJournalReader.Fact::occurred).thenComparing(WorkingJournalReader.Fact::id);

    @FunctionalInterface
    interface FactPages {
        WorkingJournalReader.Page page(WorkingJournalReader.ReadScope scope,WorkingJournalReader.Query query,
                                       WorkingJournalReader.Continuation after);
    }

    private WorkingJournalTimeline(){}
    private static Result refused(Status status){return new Result(status,Optional.empty(),List.of());}

    static Result read(WorkingJournalReader journal,WorkingJournalReader.ReadScope scope,
                       WorkingJournalReader.Query query,WorkingCgmStore store,
                       Optional<WorkingCgmStore.Source> approvedHistory,Instant observedAt,
                       Duration chartGap,Duration maximumAge,int cgmLimit){
        Objects.requireNonNull(journal);
        return read(journal,scope,query,store,approvedHistory,observedAt,chartGap,maximumAge,cgmLimit,journal::page);
    }

    // Package-local test seam; the normal route uses the scoped reader's opaque SQL continuation.
    static Result read(WorkingJournalReader journal,WorkingJournalReader.ReadScope scope,
                       WorkingJournalReader.Query query,WorkingCgmStore store,
                       Optional<WorkingCgmStore.Source> approvedHistory,Instant observedAt,
                       Duration chartGap,Duration maximumAge,int cgmLimit,FactPages pages){
        Objects.requireNonNull(journal);Objects.requireNonNull(scope);Objects.requireNonNull(query);
        Objects.requireNonNull(pages);
        var rows=new ArrayList<Row>();
        var factIds=new HashSet<String>();
        var cursors=new HashSet<WorkingJournalReader.Continuation>();
        WorkingJournalReader.Continuation cursor=null;
        WorkingJournalReader.Fact previous=null;
        long revision=-1, correctionSequence=-1;
        int pageCount=0;
        do{
            if(++pageCount>MAX_FACT_PAGES)return refused(Status.FACT_WINDOW_INCOMPLETE);
            var page=pages.page(scope,query,cursor);
            if(page==null)return refused(Status.INVALID_PROJECTION);
            if(page.status()!=WorkingJournalReader.Status.OK){
                return refused(switch(page.status()){
                    case WRONG_CONTINUATION -> Status.INVALID_PROJECTION;
                    case STALE_SNAPSHOT -> Status.FACTS_CHANGED;
                    case STALE_EPOCH, ABSENT -> cursor==null?Status.FACTS_UNAVAILABLE:Status.FACTS_CHANGED;
                    default -> Status.FACTS_UNAVAILABLE;
                });
            }
            if(page.facts().size()>query.limit() || page.revision()<0 || page.correctionSequence()<0)
                return refused(Status.INVALID_PROJECTION);
            if(pageCount==1){
                revision=page.revision();
                correctionSequence=page.correctionSequence();
            }else if(page.revision()!=revision || page.correctionSequence()!=correctionSequence){
                return refused(Status.FACTS_CHANGED);
            }
            for(var fact:page.facts()){
                var lane=fact.payload() instanceof WorkingFactPayload.MealFact ? Lane.CONFIRMED_MEAL
                    :fact.payload() instanceof WorkingFactPayload.InjectionFact ? Lane.CONFIRMED_INJECTION : null;
                if(lane==null || fact.revision()<1 || fact.revision()>revision || !inWindow(fact.occurred(),query)
                    || (previous!=null && FACT_ORDER.compare(previous,fact)>=0) || !factIds.add(fact.id()))
                    return refused(Status.INVALID_PROJECTION);
                if(rows.size()==MAX_VISIBLE_FACTS)return refused(Status.FACT_WINDOW_INCOMPLETE);
                rows.add(new Row(fact.occurred(),lane,fact.id(),Optional.of(fact),Optional.empty()));
                previous=fact;
            }
            cursor=page.next();
            if(cursor!=null && !cursors.add(cursor))return refused(Status.INVALID_PROJECTION);
            // Corrected/voided journal pages may be empty with a valid advancing raw SQL cursor.
        }while(cursor!=null);

        var cgm=WorkingCgmProjection.readElapsed(store,scope.profile(),approvedHistory,query.fromInclusive(),
            query.toExclusive(),observedAt,chartGap,maximumAge,cgmLimit);
        var nutrition=journal.nutrition(scope,new CoreFactLedger.Head(scope.epoch(),revision),correctionSequence,query);
        var head=journal.changeHead(scope);
        if(head==null || head.revision()!=revision || head.correctionSequence()!=correctionSequence)
            return refused(Status.FACTS_CHANGED);
        FoodTotals foodTotals;
        if(nutrition==null)foodTotals=FoodTotals.missing(FoodStatus.UNAVAILABLE);
        else if(nutrition.tooMany())foodTotals=FoodTotals.missing(FoodStatus.TOO_MANY);
        else{
            long countedMeals=rows.stream().filter(row->row.lane()==Lane.CONFIRMED_MEAL).count();
            if(nutrition.meals()!=countedMeals)return refused(Status.INVALID_PROJECTION);
            foodTotals=countedMeals==0?FoodTotals.missing(FoodStatus.NO_CONFIRMED_MEALS)
                :new FoodTotals(FoodStatus.REPORTED,Optional.of(nutrition));
        }
        var cgmIds=new HashSet<String>();
        if(cgm.graph().isPresent()){
            for(var segment:cgm.graph().orElseThrow().segments())for(var point:segment){
                if(!inWindow(point.measured(),query) || !cgmIds.add(point.eventId()))
                    return refused(Status.INVALID_PROJECTION);
                rows.add(new Row(point.measured(),Lane.LOCAL_CGM,point.eventId(),Optional.empty(),Optional.of(point)));
            }
        }
        rows.sort(Comparator.comparing(Row::when).thenComparing(Row::lane).thenComparing(Row::id));
        // Keep the graph's independent segments and quality/gap reasons intact for rendering.
        return new Result(Status.OK,Optional.of(cgm),rows,foodTotals);
    }
    private static boolean inWindow(Instant time,WorkingJournalReader.Query query){
        return !time.isBefore(query.fromInclusive()) && time.isBefore(query.toExclusive());
    }
}
