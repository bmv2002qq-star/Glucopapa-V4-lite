package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class CgmProjectionInstrument extends Instrumentation {
    private Bundle arguments;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);arguments=args==null?new Bundle():new Bundle(args);start();
    }
    private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    private static WorkingCgmStore.Sample row(String event,String raw,WorkingCgmStore.Unit unit,long measured){
        return new WorkingCgmStore.Sample(event,new BigDecimal(raw),unit,measured,measured+500);
    }
    private static WorkingCgmProjection.Result project(WorkingCgmStore store,String profile,
            Optional<WorkingCgmStore.Source> source,int limit) {
        return WorkingCgmProjection.read(store,profile,source,Instant.ofEpochMilli(1000),
            Instant.ofEpochMilli(8000),Instant.ofEpochMilli(9000),Duration.ofMillis(1600),Duration.ofMillis(1500),limit);
    }
    /**
     * Test-only timeline: compares read-only records on the same owner/window.
     * The chart remains a separate source; it never becomes a CORE fact or a model input.
     */
    private void verifyJournalJoin(android.content.Context context) {
        final String profile="timeline-probe";
        final Instant start=Instant.parse("2026-01-01T00:00:00Z");
        final Instant end=start.plusSeconds(90);
        final var scope=new WorkingJournalReader.ReadScope(profile,0);
        final var query=new WorkingJournalReader.Query(start,end,10);
        final var source=new WorkingCgmStore.Source("fixture.source","fixture.data","a".repeat(64),10,
            "fixture-release-10","1".repeat(64));
        final var mealTime=start.plusSeconds(25);
        final var shotTime=start.plusSeconds(40);
        final var item=new FactCodec.MealLine("row","fixture-meal","owner","v1",
            FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null));
        final var meal=new FactCodec.Meal(java.util.List.of(item),null);
        final var m02=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02);
        final var m03=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M03);

        try(var ledger=new CoreFactLedger(context); var store=new WorkingCgmStore(context)) {
            check(ledger.initializeProfile(profile),"Fixture owner initialized");
            var writer=new ConfirmedFactWriter(ledger);
            var mealReceipt=writer.confirmMeal(m02,"fixture-meal",mealTime,mealTime,meal);
            var shot=new FactCodec.Injection("fixture-injection",FactCodec.InsulinClass.RAPID,
                BigDecimal.ONE,mealReceipt.factId());
            var shotReceipt=writer.confirmInjection(m03,"fixture-shot",shotTime,shotTime,shot);
            var mg=WorkingCgmStore.Unit.MG_DL;
            store.remember(profile,source,row("cgm-start","108",mg,start.toEpochMilli()));
            store.remember(profile,source,row("cgm-mid","126",mg,start.plusSeconds(35).toEpochMilli()));
            store.remember(profile,source,row("cgm-before-conflict","126",mg,start.plusSeconds(40).toEpochMilli()));
            store.remember(profile,source,row("cgm-conflict-a","126",mg,start.plusSeconds(45).toEpochMilli()));
            store.remember(profile,source,row("cgm-conflict-b","144",mg,start.plusSeconds(45).toEpochMilli()));
            store.remember(profile,source,row("cgm-after-conflict","126",mg,start.plusSeconds(65).toEpochMilli()));
            store.remember(profile,source,row("cgm-last","126",mg,start.plusSeconds(70).toEpochMilli()));
            store.remember(profile,source,row("cgm-right-bound","144",mg,end.toEpochMilli()));
            store.remember("foreign-fixture",source,row("foreign-cgm","117",mg,start.plusSeconds(30).toEpochMilli()));

            var reader=new WorkingJournalReader(ledger);
            var facts=reader.page(scope,query,null);
            check(facts.status()==WorkingJournalReader.Status.OK && facts.revision()==2 && facts.next()==null,
                "Both owner-confirmed facts from the same bounded journal snapshot");
            check(facts.facts().stream().map(WorkingJournalReader.Fact::id).toList()
                .equals(java.util.List.of(mealReceipt.factId(),shotReceipt.factId())),"Only receipt-backed fact IDs");
            var savedMeal=(WorkingFactPayload.MealFact)facts.facts().get(0).payload();
            check(savedMeal.meal().items().get(0).nutrients().carbsG()==null,"Unknown carbohydrates remain unknown");
            var savedShot=(WorkingFactPayload.InjectionFact)facts.facts().get(1).payload();
            check(mealReceipt.factId().equals(savedShot.injection().mealFactId()),"Explicit shot-to-meal link preserved");

            var approved=WorkingCgmProjection.read(store,profile,Optional.of(source),start,end,end,
                Duration.ofMinutes(1),Duration.ofMinutes(2),10);
            check(approved.status()==WorkingCgmProjection.Status.LOCAL_ROWS
                && approved.request().source().equals(Optional.of(source)),"Exact TEST fixture identity in chart provenance");
            var graph=approved.graph().orElseThrow();
            check(!graph.historyProven(),"A visible chart is not proof of history completeness");
            var expected=java.util.List.of("LOCAL_CGM:cgm-start","CONFIRMED_MEAL:"+mealReceipt.factId(),
                "LOCAL_CGM:cgm-mid","LOCAL_CGM:cgm-before-conflict","CONFIRMED_INJECTION:"+shotReceipt.factId(),
                "LOCAL_CGM:cgm-after-conflict","LOCAL_CGM:cgm-last");
            var joined=WorkingJournalTimeline.read(reader,scope,query,store,Optional.of(source),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(joined.status()==WorkingJournalTimeline.Status.OK
                && joined.cgmStatus().equals(Optional.of(WorkingCgmProjection.Status.LOCAL_ROWS))
                && ids(joined).equals(expected),"Shared half-open timeline, explicit provenance, no foreign CGM");
            var request=new WorkingCgmProjection.Request(profile,Optional.of(source),start,end);
            final Throwable[] renderFailure={null};
            runOnMainSync(()->{
                try{verifyTimelineView(context,joined,request);}
                catch(RuntimeException|AssertionError failure){renderFailure[0]=failure;}
            });
            if(renderFailure[0]!=null)throw new AssertionError("Native timeline did not render",renderFailure[0]);
            var denied=WorkingJournalTimeline.read(reader,scope,query,store,Optional.empty(),end,
                Duration.ofMinutes(1),Duration.ofMinutes(2),10);
            check(denied.status()==WorkingJournalTimeline.Status.OK
                && denied.cgmStatus().equals(Optional.of(WorkingCgmProjection.Status.SOURCE_NOT_APPROVED))
                && ids(denied).equals(java.util.List.of(expected.get(1),expected.get(4))),
                "Unapproved history adds nothing to the existing journal");
            var singleRowPages=new WorkingJournalReader.Query(start,end,1);
            var paged=WorkingJournalTimeline.read(reader,scope,singleRowPages,
                store,Optional.of(source),end,Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(paged.equals(joined),"Two real SQLite fact pages produce exactly the same timeline as one");
            var first=reader.page(scope,singleRowPages,null);
            check(first.next()!=null && first.facts().size()==1,"Positive replay fixture has a real cursor");
            var stalled=WorkingJournalTimeline.read(reader,scope,singleRowPages,
                store,Optional.of(source),end,Duration.ofSeconds(15),Duration.ofMinutes(2),10,
                (s,q,c)->new WorkingJournalReader.Page(first.status(),first.revision(),first.correctionSequence(),
                    java.util.List.of(),first.next()));
            checkRefused(stalled,WorkingJournalTimeline.Status.INVALID_PROJECTION,"Replayed empty-page cursor");
            var wrongScope=WorkingJournalTimeline.read(reader,scope,singleRowPages,
                store,Optional.of(source),end,Duration.ofSeconds(15),Duration.ofMinutes(2),10,
                (s,q,c)->reader.page(c==null?s:new WorkingJournalReader.ReadScope("foreign-fixture",0),q,c));
            checkRefused(wrongScope,WorkingJournalTimeline.Status.INVALID_PROJECTION,"Cross-profile continuation");
            var stale=WorkingJournalTimeline.read(reader,new WorkingJournalReader.ReadScope(profile,1),query,
                store,Optional.of(source),end,Duration.ofMinutes(1),Duration.ofMinutes(2),10);
            check(stale.status()==WorkingJournalTimeline.Status.FACTS_UNAVAILABLE && stale.rows().isEmpty(),
                "A stale ledger epoch cannot carry CGM rows across the fence");
            var after=reader.page(scope,query,null);
            check(after.revision()==facts.revision() && after.correctionSequence()==facts.correctionSequence()
                && after.facts().equals(facts.facts()),"Joined display did not change the facts or the journal head");

            var correctionSequence=new java.util.concurrent.atomic.AtomicLong();
            var corrected=new WorkingJournalReader(ledger,(db,s,revision)->new WorkingJournalReader.ProjectedSnapshot(){
                private final long sequence=correctionSequence.get();
                @Override public long correctionSequence(){return sequence;}
                @Override public WorkingJournalReader.Effective apply(WorkingJournalReader.Fact fact){
                    return new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VISIBLE,fact.payload());
                }
            });
            var correctionChanged=WorkingJournalTimeline.read(corrected,scope,singleRowPages,store,
                Optional.of(source),end,Duration.ofSeconds(15),Duration.ofMinutes(2),10,(s,q,c)->{
                    var page=corrected.page(s,q,c);
                    correctionSequence.incrementAndGet();
                    return page;
                });
            checkRefused(correctionChanged,WorkingJournalTimeline.Status.FACTS_CHANGED,"Correction changed between real reads");
            var revisionChanged=WorkingJournalTimeline.read(reader,scope,singleRowPages,store,
                Optional.of(source),end,Duration.ofSeconds(15),Duration.ofMinutes(2),10,(s,q,c)->{
                    if(c!=null)writer.confirmMeal(m02,"mutating-test",end,end,meal);
                    return reader.page(s,q,c);
                });
            checkRefused(revisionChanged,WorkingJournalTimeline.Status.FACTS_CHANGED,"Ledger revision changed between pages");
            var postReadChanged=WorkingJournalTimeline.read(reader,scope,singleRowPages,store,
                Optional.of(source),end,Duration.ofSeconds(15),Duration.ofMinutes(2),10,(s,q,c)->{
                    var page=reader.page(s,q,c);
                    if(c!=null)writer.confirmMeal(m02,"post-read-test",end,end,meal);
                    return page;
                });
            checkRefused(postReadChanged,WorkingJournalTimeline.Status.FACTS_CHANGED,"Ledger changed after final page");

            var cappedScope=new WorkingJournalReader.ReadScope("timeline-cap",0);
            check(ledger.initializeProfile(cappedScope.profile()),"Cap fixture owner initialized");
            var cappedWriter=new ConfirmedFactWriter.VerifiedScope(cappedScope.profile(),0,ConfirmedFactWriter.Role.M02);
            for(int k=0;k<WorkingJournalTimeline.MAX_FACT_PAGES;k++)
                writer.confirmMeal(cappedWriter,"cap-"+k,start,start,meal);
            var exact=WorkingJournalTimeline.read(reader,cappedScope,singleRowPages,store,Optional.of(source),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(exact.status()==WorkingJournalTimeline.Status.OK
                && exact.rows().size()==WorkingJournalTimeline.MAX_FACT_PAGES,"Exactly 32 real tied-time pages succeed");
            writer.confirmMeal(cappedWriter,"over-page-cap",start,start,meal);
            var over=WorkingJournalTimeline.read(reader,cappedScope,singleRowPages,store,Optional.of(source),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            checkRefused(over,WorkingJournalTimeline.Status.FACT_WINDOW_INCOMPLETE,"33rd page refuses whole timeline");
            verifySparsePages(ledger,writer,meal,store,source,start,end);

        }
    }

    private static void checkRefused(WorkingJournalTimeline.Result result,WorkingJournalTimeline.Status expected,
                                     String label){
        check(result.status()==expected && result.rows().isEmpty() && result.cgmProjection().isEmpty(),label);
    }

    private static void verifySparsePages(CoreFactLedger ledger,ConfirmedFactWriter writer,FactCodec.Meal meal,
                                          WorkingCgmStore store,WorkingCgmStore.Source source,Instant start,Instant end) {
        var scope=new WorkingJournalReader.ReadScope("timeline-sparse",0);
        check(ledger.initializeProfile(scope.profile()),"Sparse fixture owner initialized");
        var owner=new ConfirmedFactWriter.VerifiedScope(scope.profile(),0,ConfirmedFactWriter.Role.M02);
        for(int k=0;k<100;k++)writer.confirmMeal(owner,"voided-"+k,start,start,meal);
        var remainingAt=start.plusSeconds(1);
        var remaining=writer.confirmMeal(owner,"not-voided",remainingAt,remainingAt,meal);
        var reader=new WorkingJournalReader(ledger,(db,s,revision)->new WorkingJournalReader.ProjectedSnapshot(){
            @Override public long correctionSequence(){return 1;}
            @Override public WorkingJournalReader.Effective apply(WorkingJournalReader.Fact fact){
                return fact.occurred().equals(start)
                    ?new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VOIDED,null)
                    :new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VISIBLE,fact.payload());
            }
        });
        var query=new WorkingJournalReader.Query(start,end,1);
        var first=reader.page(scope,query,null);
        check(first.status()==WorkingJournalReader.Status.OK && first.facts().isEmpty() && first.next()!=null,
            "Real SQLite empty visibility page still advances its raw cursor");
        var mixed=WorkingJournalTimeline.read(reader,scope,query,store,Optional.of(source),end,
            Duration.ofSeconds(15),Duration.ofMinutes(2),10);
        check(mixed.status()==WorkingJournalTimeline.Status.OK
            && ids(mixed).equals(java.util.List.of("CONFIRMED_MEAL:"+remaining.factId())),
            "Sparse owner journal follows cursor to the surviving meal without reviving voided rows");
    }

    private void verifyPinnedFoodTotals(android.content.Context context){
        var scope=new WorkingJournalReader.ReadScope("timeline-nutrition",0);
        var start=Instant.parse("2026-04-01T00:00:00Z");
        var end=start.plusSeconds(120);
        var query=new WorkingJournalReader.Query(start,end,1);
        var source=new WorkingCgmStore.Source("fixture.source","fixture.data","c".repeat(64),10,
            "fixture-release-10","2".repeat(64));
        var known=fixtureMeal(new BigDecimal("3.25"),BigDecimal.ZERO,new BigDecimal("0.5"),new BigDecimal("7.125"));
        var unknown=fixtureMeal(null,BigDecimal.ZERO,null,new BigDecimal("4.25"));
        var outside=fixtureMeal(new BigDecimal("9"),BigDecimal.ONE,BigDecimal.ONE,BigDecimal.TEN);
        try(var ledger=new CoreFactLedger(context);var store=new WorkingCgmStore(context)){
            check(ledger.initializeProfile(scope.profile())&&ledger.initializeProfile("timeline-nutrition-foreign"),
                "Separate synthetic owners");
            var writer=new ConfirmedFactWriter(ledger);
            var owner=new ConfirmedFactWriter.VerifiedScope(scope.profile(),0,ConfirmedFactWriter.Role.M02);
            var other=new ConfirmedFactWriter.VerifiedScope("timeline-nutrition-foreign",0,ConfirmedFactWriter.Role.M02);
            writer.confirmMeal(owner,"known",start,start,known);
            var withheld=writer.confirmMeal(owner,"unknown",start.plusSeconds(2),start.plusSeconds(2),unknown);
            writer.confirmMeal(owner,"outside",end,end,outside);
            writer.confirmMeal(other,"other-owner",start,start,outside);
            store.remember(scope.profile(),source,row("food-cgm","108",WorkingCgmStore.Unit.MG_DL,start.toEpochMilli()));
            var reader=new WorkingJournalReader(ledger);
            var absent=WorkingJournalTimeline.read(reader,scope,query,store,Optional.empty(),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            var present=WorkingJournalTimeline.read(reader,scope,query,store,Optional.of(source),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(absent.status()==WorkingJournalTimeline.Status.OK && present.status()==WorkingJournalTimeline.Status.OK
                && present.cgmStatus().equals(Optional.of(WorkingCgmProjection.Status.LOCAL_ROWS))
                && absent.cgmStatus().equals(Optional.of(WorkingCgmProjection.Status.SOURCE_NOT_APPROVED))
                && present.foodTotals().equals(absent.foodTotals()),"CGM absence does not alter confirmed nutrition");
            var n=present.foodTotals().reported().orElseThrow();
            check(n.meals()==2 && n.carbs()==null && n.protein().signum()==0 && n.fat()==null
                && n.energy().compareTo(new BigDecimal("11.375"))==0
                && n.missing().equals(new WorkingJournalReader.MissingNutrients(1,0,1,0)),
                "Pinned totals keep unknown distinct from explicit zero and exclude other owner and end boundary");
            var noMeals=WorkingJournalTimeline.read(reader,scope,new WorkingJournalReader.Query(start.plusSeconds(3),end,1),
                store,Optional.empty(),end,Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(noMeals.foodTotals().status()==WorkingJournalTimeline.FoodStatus.NO_CONFIRMED_MEALS
                && noMeals.foodTotals().reported().isEmpty(),"No confirmed meals has no numeric zero summary");

            var corrected=new WorkingJournalReader(ledger,(db,s,revision)->new WorkingJournalReader.ProjectedSnapshot(){
                @Override public long correctionSequence(){return 1;}
                @Override public WorkingJournalReader.Effective apply(WorkingJournalReader.Fact fact){
                    if(fact.id().equals(withheld.factId()))
                        return new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VOIDED,null);
                    return new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VISIBLE,fact.payload());
                }
            });
            var effective=WorkingJournalTimeline.read(corrected,scope,query,store,Optional.empty(),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10).foodTotals().reported().orElseThrow();
            check(effective.meals()==1 && effective.carbs().compareTo(new BigDecimal("3.25"))==0
                && effective.energy().compareTo(new BigDecimal("7.125"))==0
                && effective.missing().equals(new WorkingJournalReader.MissingNutrients(0,0,0,0)),
                "Pinned correction excludes a voided meal from totals and missing counts");

            final Throwable[] failure={null};
            runOnMainSync(()->{
                try{
                    var view=new WorkingJournalTimelineView(context);
                    var request=new WorkingCgmProjection.Request(scope.profile(),Optional.empty(),start,end);
                    view.show(absent,request);
                    var summary=(android.widget.TextView)view.getChildAt(4);
                    var text=summary.getText().toString();
                    check(text.contains("Углеводы: неизвестно в 1 из 2")
                        && text.contains("Белки: 0 г")&&text.contains("Энергия: 11.375 ккал"),
                        "Native view differentiates unknown and zero when CGM is unavailable");
                    view.show(absent,new WorkingCgmProjection.Request(scope.profile(),Optional.empty(),
                        start.plusSeconds(1),end));
                    check(summary.getText().length()==0,"Mismatched time clears stale nutrition summary");
                }catch(RuntimeException|AssertionError error){failure[0]=error;}
            });
            if(failure[0]!=null)throw new AssertionError("Confirmed nutrition view failed",failure[0]);
        }
    }

    private static FactCodec.Meal fixtureMeal(BigDecimal carbs,BigDecimal protein,BigDecimal fat,BigDecimal kcal){
        return new FactCodec.Meal(java.util.List.of(new FactCodec.MealLine("row","fixture","owner","v1",
            FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(carbs,protein,fat,kcal))),null);
    }

    private void verifyAllUnusableTimeline(android.content.Context context){
        var scope=new WorkingJournalReader.ReadScope("timeline-unusable",0);
        var start=Instant.parse("2026-05-01T00:00:00Z");
        var end=start.plusSeconds(60);
        var query=new WorkingJournalReader.Query(start,end,2);
        var source=new WorkingCgmStore.Source("fixture.source","fixture.data","d".repeat(64),10,
            "fixture-release-10","3".repeat(64));
        var mg=WorkingCgmStore.Unit.MG_DL;
        try(var ledger=new CoreFactLedger(context);var store=new WorkingCgmStore(context)){
            check(ledger.initializeProfile(scope.profile()),"Unusable fixture owner initialized");
            var writer=new ConfirmedFactWriter(ledger);
            var m02=new ConfirmedFactWriter.VerifiedScope(scope.profile(),0,ConfirmedFactWriter.Role.M02);
            var m03=new ConfirmedFactWriter.VerifiedScope(scope.profile(),0,ConfirmedFactWriter.Role.M03);
            var meal=writer.confirmMeal(m02,"meal",start,start,fixtureMeal(null,BigDecimal.ZERO,null,null));
            writer.confirmInjection(m03,"shot",start,start,new FactCodec.Injection("fixture-medication",
                FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
            long at=start.plusSeconds(10).toEpochMilli();
            store.remember(scope.profile(),source,row("conflict-a","108",mg,at));
            store.remember(scope.profile(),source,row("conflict-b","126",mg,at));
            store.remember(scope.profile(),source,new WorkingCgmStore.Sample("received-too-late",new BigDecimal("144"),
                mg,start.plusSeconds(20).toEpochMilli(),end.plusMillis(500).toEpochMilli()));
            var reader=new WorkingJournalReader(ledger);
            var timeline=WorkingJournalTimeline.read(reader,scope,query,store,Optional.of(source),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            var cgm=timeline.cgmProjection().orElseThrow();
            check(timeline.status()==WorkingJournalTimeline.Status.OK
                && cgm.status()==WorkingCgmProjection.Status.LOCAL_ROWS_UNUSABLE
                && cgm.qualityCounts().equals(new WorkingCgmProjection.QualityCounts(0,1,1))
                && cgm.graph().isEmpty() && timeline.rows().size()==2
                && timeline.rows().stream().noneMatch(r->r.lane()==WorkingJournalTimeline.Lane.LOCAL_CGM),
                "Only one conflict and one invalid bucket, not numeric CGM");
            var denied=WorkingJournalTimeline.read(reader,scope,query,store,Optional.empty(),end,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(denied.cgmProjection().orElseThrow().qualityCounts().equals(new WorkingCgmProjection.QualityCounts(0,0,0)),
                "No diagnostics from an unapproved source");
            final Throwable[] failure={null};
            runOnMainSync(()->{
                try{
                    var view=new WorkingJournalTimelineView(context);
                    view.show(timeline,cgm.request());
                    var quality=(android.widget.TextView)view.getChildAt(2);
                    var facts=(android.widget.LinearLayout)view.getChildAt(3);
                    check(quality.getText().toString().contains("конфликт времени 1; непригодные точки 1")
                        && facts.getChildCount()==2,"Native quality counts and both accounting rows remain");
                    view.show(denied,denied.cgmProjection().orElseThrow().request());
                    check(!quality.getText().toString().contains("конфликт времени")
                        && facts.getChildCount()==2,"Source denial clears counts without dropping facts");
                }catch(RuntimeException|AssertionError e){failure[0]=e;}
            });
            if(failure[0]!=null)throw new AssertionError("All-unusable timeline did not render",failure[0]);
        }
    }

    private void verifyElapsedCalendarTimeline(android.content.Context context){
        var zone=java.time.ZoneOffset.ofHours(3);
        var date=java.time.LocalDate.parse("2026-06-01");
        var start=date.atStartOfDay(zone).toInstant();
        var end=date.plusDays(1).atStartOfDay(zone).toInstant();
        check(start.equals(Instant.parse("2026-05-31T21:00:00Z")),"Local +03 midnight is not UTC midnight");
        var observed=start.plus(Duration.ofHours(12));
        var scope=new WorkingJournalReader.ReadScope("timeline-elapsed",0);
        var query=new WorkingJournalReader.Query(start,end,1);
        var source=new WorkingCgmStore.Source("fixture.source","fixture.data","e".repeat(64),10,
            "fixture-release-10","4".repeat(64));
        try(var ledger=new CoreFactLedger(context);var store=new WorkingCgmStore(context)){
            check(ledger.initializeProfile(scope.profile()),"Calendar fixture owner initialized");
            var writer=new ConfirmedFactWriter(ledger);
            var m02=new ConfirmedFactWriter.VerifiedScope(scope.profile(),0,ConfirmedFactWriter.Role.M02);
            var m03=new ConfirmedFactWriter.VerifiedScope(scope.profile(),0,ConfirmedFactWriter.Role.M03);
            var meal=writer.confirmMeal(m02,"local-midnight",start,start,
                fixtureMeal(new BigDecimal("3.25"),BigDecimal.ZERO,null,null));
            var shotTime=observed.plusSeconds(1);
            var shot=writer.confirmInjection(m03,"outside-elapsed",shotTime,shotTime,
                new FactCodec.Injection("fixture-medication",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
            for(int delta=-1;delta<=1;delta++){
                long timestamp=observed.toEpochMilli()+delta;
                store.remember(scope.profile(),source,new WorkingCgmStore.Sample("cutoff-"+delta,new BigDecimal("108"),
                    WorkingCgmStore.Unit.MG_DL,timestamp,timestamp));
            }
            var reader=new WorkingJournalReader(ledger);
            var today=WorkingJournalTimeline.read(reader,scope,query,store,Optional.of(source),observed,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            var cgm=today.cgmProjection().orElseThrow();
            check(today.status()==WorkingJournalTimeline.Status.OK
                && cgm.request().equals(new WorkingCgmProjection.Request(scope.profile(),Optional.of(source),start,end))
                && cgm.elapsedEnd().equals(Optional.of(observed)) && !cgm.graph().orElseThrow().historyProven()
                && ids(today).equals(java.util.List.of("CONFIRMED_MEAL:"+meal.factId(),"LOCAL_CGM:cutoff--1",
                    "CONFIRMED_INJECTION:"+shot.factId()))
                && today.foodTotals().reported().orElseThrow().carbs().compareTo(new BigDecimal("3.25"))==0,
                "Today's full accounting and nutrition remain, CGM excludes exact and later observation timestamps");
            var fractional=WorkingJournalTimeline.read(reader,scope,query,store,Optional.of(source),
                observed.plusNanos(1),Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(ids(fractional).contains("LOCAL_CGM:cutoff-0") && !ids(fractional).contains("LOCAL_CGM:cutoff-1"),
                "Fractional observation preserves only any whole-millisecond sample strictly before it");
            var future=WorkingJournalTimeline.read(reader,scope,query,store,Optional.of(source),start,
                Duration.ofSeconds(15),Duration.ofMinutes(2),10);
            check(future.cgmStatus().equals(Optional.of(WorkingCgmProjection.Status.NO_ELAPSED_WINDOW))
                && future.cgmProjection().orElseThrow().graph().isEmpty()
                && future.foodTotals().equals(today.foodTotals())
                && ids(future).equals(java.util.List.of("CONFIRMED_MEAL:"+meal.factId(),"CONFIRMED_INJECTION:"+shot.factId())),
                "A period with zero elapsed time returns accounting without reading future CGM");
            final Throwable[] failure={null};
            runOnMainSync(()->{
                try{
                    var view=new WorkingJournalTimelineView(context);
                    view.show(today,cgm.request());
                    var facts=(android.widget.LinearLayout)view.getChildAt(3);
                    var details=(android.widget.TextView)view.getChildAt(2);
                    check(facts.getChildCount()==2 && details.getText().toString().contains("только прошедшая часть"),
                        "Native TEST timeline labels the elapsed subset while displaying both facts");
                    view.show(today,new WorkingCgmProjection.Request(scope.profile(),Optional.of(source),start,end.plusSeconds(1)));
                    check(facts.getChildCount()==0 && details.getText().length()==0,"Alternate period clears the stale response");
                    view.show(future,future.cgmProjection().orElseThrow().request());
                    check(facts.getChildCount()==2 && details.getText().toString().contains("ещё нет прошедшего времени"),
                        "Future-only CGM hint leaves both accounting rows available");
                }catch(RuntimeException|AssertionError e){failure[0]=e;}
            });
            if(failure[0]!=null)throw new AssertionError("Elapsed native timeline failed",failure[0]);
        }
    }

    private static void verifyTimelineView(android.content.Context context,WorkingJournalTimeline.Result joined,
                                           WorkingCgmProjection.Request request) {
        var preserved=joined.cgmProjection().orElseThrow().graph().orElseThrow();
        check(preserved.segments().size()==3 && preserved.gaps().stream().map(g->g.reason()).toList()
            .equals(java.util.List.of("MISSING_INTERVAL","TIMESTAMP_CONFLICT")),"Timeline keeps separate CGM gap reasons");
        var view=new WorkingJournalTimelineView(context);
        view.show(joined,request);
        var gaps=(android.widget.TextView)view.getChildAt(2);
        check(gaps.getText().toString().contains("пропуски 1; конфликт времени 1"),"Visible CGM gap reasons");
        var facts=(android.widget.LinearLayout)view.getChildAt(3);
        check(facts.getChildCount()==2
                && ((android.widget.TextView)facts.getChildAt(0)).getText().toString().startsWith("Подтверждённая еда")
                && ((android.widget.TextView)facts.getChildAt(1)).getText().toString().startsWith("Подтверждённая инъекция"),
            "Renderer keeps the confirmed accounting rows separate from CGM");
        var chart=view.getChildAt(1);
        final int width=450,height=200,ink=android.graphics.Color.rgb(0,120,130);
        chart.layout(0,0,width,height);
        var bitmap=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888);
        try {
            bitmap.eraseColor(android.graphics.Color.WHITE);
            chart.draw(new android.graphics.Canvas(bitmap));
            var middle=preserved.segments().get(1).get(0).mmolL().doubleValue();
            int y=Math.round((float)(height*(.88-(.88-.06)*middle/10.0)));
            check(hasInk(bitmap,chartX(width,37),y,ink),"Within a valid CGM segment draw a continuous line");
            check(!hasInk(bitmap,chartX(width,52),y,ink),"Conflict gap has no bridge between valid CGM segments");
        } finally {bitmap.recycle();}
        view.show(joined,new WorkingCgmProjection.Request(request.profile(),request.source(),
            request.start().plusSeconds(1),request.end()));
        check(facts.getChildCount()==0 && gaps.getText().length()==0,"Changing period clears facts and chart state");
    }
    private static int chartX(int width,int seconds){return Math.round(width*(.12f+.84f*seconds/90f));}
    private static boolean hasInk(android.graphics.Bitmap bitmap,int x,int y,int ink){
        for(int d=-2;d<=2;d++)if(bitmap.getPixel(x,y+d)==ink)return true;
        return false;
    }
    private static java.util.List<String> ids(WorkingJournalTimeline.Result result) {
        return result.rows().stream().map(row->row.lane().name()+":"+row.id()).toList();
    }
    private void awaitLauncher(android.app.Activity screen){
        for(int attempt=0;attempt<100;attempt++){
            final boolean[] ready={false};
            runOnMainSync(()->{
                var content=(android.view.ViewGroup)screen.findViewById(android.R.id.content);
                if(content!=null && content.getChildCount()>0){
                    var scroll=(android.widget.ScrollView)content.getChildAt(0);
                    var body=(android.widget.LinearLayout)scroll.getChildAt(0);
                    ready[0]=body.getChildAt(1).isEnabled();
                }
            });
            if(ready[0])return;
            android.os.SystemClock.sleep(50);
        }
        throw new AssertionError("Launcher synthetic SQLite read did not finish");
    }

    private static java.util.List<CoreFactLedger.Receipt> launcherReceipts(android.content.Context context){
        var fixture=TestTimelineUi.fixtureContext(context);
        check(!fixture.getDatabasePath(CoreFactLedger.DB).equals(context.getDatabasePath(CoreFactLedger.DB))
            && !fixture.getDatabasePath(WorkingCgmStore.DB).equals(context.getDatabasePath(WorkingCgmStore.DB)),
            "Launcher SQL uses distinct fixture paths");
        try(var ledger=new CoreFactLedger(fixture)){
            var p=TestTimelineUi.PROFILE;
            var m02=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M02);
            var m03=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M03);
            var writer=new ConfirmedFactWriter(ledger);
            var meal=writer.receipt(m02,TestTimelineUi.MEAL_REQUEST);
            var shot=writer.receipt(m03,TestTimelineUi.SHOT_REQUEST);
            var reader=new WorkingJournalReader(ledger);
            var scope=new WorkingJournalReader.ReadScope(p,0);
            var head=ledger.head(p);
            var page=reader.page(scope,new WorkingJournalReader.Query(TestTimelineUi.START,TestTimelineUi.END,2),null);
            check(head.revision()==2 && page.status()==WorkingJournalReader.Status.OK && page.next()==null
                && page.facts().stream().map(WorkingJournalReader.Fact::id).toList()
                    .equals(java.util.List.of(meal.factId(),shot.factId()))
                && meal.status()==CoreFactLedger.Status.COMMITTED && shot.status()==CoreFactLedger.Status.COMMITTED
                && reader.linkedMeal(scope,head,shot.factId()).id().equals(meal.factId()),
                "Only two authentic receipts in SQL and explicit injection link resolves");
            return java.util.List.of(meal,shot);
        }
    }

    private static android.widget.LinearLayout launcherBody(android.app.Activity screen){
        var content=(android.view.ViewGroup)screen.findViewById(android.R.id.content);
        return (android.widget.LinearLayout)((android.widget.ScrollView)content.getChildAt(0)).getChildAt(0);
    }

    private void awaitCorrectionText(android.app.Activity screen,String text){
        for(int attempt=0;attempt<100;attempt++){
            final boolean[] ready={false};
            runOnMainSync(()->ready[0]=((android.widget.TextView)launcherBody(screen).getChildAt(3))
                .getText().toString().contains(text));
            if(ready[0])return;
            android.os.SystemClock.sleep(50);
        }
        throw new AssertionError("Correction did not render expected TEST portion: "+text);
    }

    private void clickCorrection(android.app.Activity screen,int child){
        final boolean[] clicked={false};
        runOnMainSync(()->{
            var button=(android.widget.Button)launcherBody(screen).getChildAt(child);
            clicked[0]=button.isEnabled()&&button.performClick();
        });
        check(clicked[0],"Expected enabled TEST correction button");
    }

    private void awaitConfirmButton(android.app.Activity screen){
        for(int attempt=0;attempt<100;attempt++){
            final boolean[] ready={false};
            runOnMainSync(()->{
                var button=(android.widget.Button)launcherBody(screen).getChildAt(4);
                ready[0]=button.isEnabled()&&button.getText().toString().contains("Подтвердить");
            });
            if(ready[0])return;
            android.os.SystemClock.sleep(50);
        }
        throw new AssertionError("Native correction preview ticket did not become ready");
    }

    private static void verifyEffectivePortion(CoreFactLedger ledger,java.util.List<CoreFactLedger.Receipt> receipts,
                                               long sequence,String amount){
        var scope=new WorkingJournalReader.ReadScope(TestTimelineUi.PROFILE,0);
        var reader=new WorkingJournalReader(ledger,new WorkingCorrectionJournalProjection(()->TestTimelineUi.PROFILE));
        var query=new WorkingJournalReader.Query(TestTimelineUi.START,TestTimelineUi.END,2);
        var page=reader.page(scope,query,null);
        check(page.status()==WorkingJournalReader.Status.OK && page.correctionSequence()==sequence
            && page.revision()==2 && page.facts().size()==2
            && page.facts().get(0).id().equals(receipts.get(0).factId())
            && page.facts().get(0).occurred().equals(TestTimelineUi.START.plusSeconds(25))
            && page.facts().get(0).amended()==(sequence==1)
            && page.facts().get(1).id().equals(receipts.get(1).factId())
            && page.facts().get(1).occurred().equals(TestTimelineUi.START.plusSeconds(40)),
            "Native owner scope retains exact original IDs, occurrence times and a single correction sequence");
        var meal=((WorkingFactPayload.MealFact)page.facts().get(0).payload()).meal();
        var shot=((WorkingFactPayload.InjectionFact)page.facts().get(1).payload()).injection();
        check(meal.items().get(0).nutrients().carbsG().compareTo(new BigDecimal("3.25"))==0
            && meal.items().get(1).portion().compareTo(new BigDecimal(amount))==0
            && meal.items().get(1).nutrients().carbsG()==null
            && receipts.get(0).factId().equals(shot.mealFactId()),
            "Frozen catalogue value, manual unknown nutrient, effective portion and injection link");
    }

    private void verifyLauncherCorrection(android.app.Activity screen,android.content.Context fixture,
                                          java.util.List<CoreFactLedger.Receipt> receipts,boolean coldReopen){
        try(var ledger=new CoreFactLedger(fixture)){
            if(coldReopen){
                awaitCorrectionText(screen,"Исправленная пробная порция: 2 г");
                verifyEffectivePortion(ledger,receipts,1,"2");
                return;
            }
            verifyEffectivePortion(ledger,receipts,0,"1");
            var request=TestTimelineUi.correctionRequest(receipts.get(0).factId());
            var preview=new WorkingCorrectionPreview(ledger,()->TestTimelineUi.PROFILE,android.os.SystemClock::elapsedRealtime);
            var writer=new WorkingCorrectionWriter(ledger::getWritableDatabase,preview);
            clickCorrection(screen,4);
            awaitConfirmButton(screen);
            clickCorrection(screen,5);
            verifyEffectivePortion(ledger,receipts,0,"1");
            check(writer.lookup(request).code()==WorkingCorrectionWriter.Code.NOT_FOUND,
                "Cancel closes the preview without event or correction receipt");
            var older=preview.prepare(request,new CoreFactLedger.Head(0,2),0);
            check(older.status()==WorkingCorrectionPreview.Status.MATCHED_FOR_PREVIEW_ONLY,"Held older ticket before confirmation");
            try(var stale=older.ticket()){
                clickCorrection(screen,4);
                awaitConfirmButton(screen);
                clickCorrection(screen,4);
                awaitCorrectionText(screen,"Исправленная пробная порция: 2 г");
                check(writer.confirmed(stale).code()==WorkingCorrectionWriter.Code.DENIED
                    && writer.confirmed(stale).code()==WorkingCorrectionWriter.Code.DENIED,
                    "Older and repeated native preview cannot append a second event");
            }
            verifyEffectivePortion(ledger,receipts,1,"2");
            check(writer.lookup(request).code()==WorkingCorrectionWriter.Code.EXISTING,"Exactly one verified correction receipt");
            final boolean[] rendering={false};
            runOnMainSync(()->{
                var body=launcherBody(screen);
                var timeline=(WorkingJournalTimelineView)body.getChildAt(2);
                var gaps=(android.widget.TextView)timeline.getChildAt(2);
                var summary=(android.widget.TextView)timeline.getChildAt(4);
                rendering[0]=gaps.getText().toString().contains("пропуски 1; конфликт времени 1")
                    && summary.getText().toString().contains("Углеводы: неизвестно в 1 из 1")
                    && !body.getChildAt(4).isEnabled();
            });
            check(rendering[0],"Graph and incomplete nutrition remain; public control refuses repeat");
        }
    }

    private void drainLauncherReads() throws InterruptedException {
        var queued=new java.util.concurrent.CountDownLatch(1);
        TestTimelineUi.afterQueuedReads(queued::countDown);
        check(queued.await(8,java.util.concurrent.TimeUnit.SECONDS),"Real TEST SQLite source reads completed");
        waitForIdleSync();
    }

    private void checkLauncherSourceMode(android.app.Activity screen,boolean wantCgm){
        final boolean[] valid={false};
        runOnMainSync(()->{
            var body=launcherBody(screen);
            var timeline=(WorkingJournalTimelineView)body.getChildAt(2);
            var detail=(android.widget.TextView)timeline.getChildAt(2);
            var facts=(android.widget.LinearLayout)timeline.getChildAt(3);
            var summary=(android.widget.TextView)timeline.getChildAt(4);
            valid[0]=facts.getChildCount()==2 && summary.getText().toString().contains("Углеводы: неизвестно в 1 из 1")
                && detail.getText().toString().contains("пропуски 1; конфликт времени 1")==wantCgm;
        });
        check(valid[0],wantCgm?"Exact pin restored only after real read":"No CGM including after a late admitted callback");
    }

    private TestTimelineUi.RefreshProof refreshProof(android.app.Activity screen){
        var proof=new java.util.concurrent.atomic.AtomicReference<TestTimelineUi.RefreshProof>();
        runOnMainSync(()->proof.set((TestTimelineUi.RefreshProof)launcherBody(screen).getChildAt(1).getTag()));
        return proof.get();
    }

    private void verifyLiveSourceRefresh(android.app.Activity screen,android.content.Context fixture) throws Exception {
        check(TestTimelineUi.mismatchedSourceIsRejected(fixture),"Wrong release and signer return no rows through real scoped SQLite");
        clickCorrection(screen,1);
        checkLauncherSourceMode(screen,false);
        drainLauncherReads();
        checkLauncherSourceMode(screen,false);
        var before=refreshProof(screen);
        // Queue an allowed read and immediately revoke in one main-loop dispatch. Its actual
        // completed callback then competes with the second (denied) result, with no artificial sleep.
        final boolean[] clicked={false};
        runOnMainSync(()->{
            var button=(android.widget.Button)launcherBody(screen).getChildAt(1);
            clicked[0]=button.isEnabled()&&button.performClick()&&button.isEnabled()&&button.performClick();
        });
        check(clicked[0],"Admit and revoke were dispatched in the same main-loop turn");
        checkLauncherSourceMode(screen,false);
        drainLauncherReads();
        checkLauncherSourceMode(screen,false);
        var stale=refreshProof(screen);
        check(stale.applied()==before.applied() && stale.lateAdmitted()==before.lateAdmitted()+1,
            "A valid stale SQLite result reached the screen but was discarded before applying");
        clickCorrection(screen,1);
        drainLauncherReads();
        checkLauncherSourceMode(screen,true);
        check(refreshProof(screen).applied()==before.applied()+1,"One fresh exact result was applied");
    }

    private java.util.List<CoreFactLedger.Receipt> verifyTimelineLauncher(android.content.Context context,boolean coldReopen) throws Exception {
        var pkg=context.getPackageName();
        var manager=context.getPackageManager();
        var info=manager.getPackageInfo(pkg,android.content.pm.PackageManager.GET_PERMISSIONS);
        check((info.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_TEST_ONLY)!=0,
            "Launcher exists only in the install-with-test-flag variant");
        check(info.requestedPermissions==null || info.requestedPermissions.length==0,
            "Launcher probe requests no network, storage, or other permission");
        var launch=manager.getLaunchIntentForPackage(pkg);
        check(launch!=null && "org.glukopapa.v4.lite.research.JournalTimelineTestActivity"
            .equals(launch.getComponent().getClassName()),"Android package launcher resolves to the TEST timeline");
        launch.putExtra("test_show_cgm",false).putExtra("external_value","external-probe-text");
        var fixture=TestTimelineUi.fixtureContext(context);
        var factsFile=fixture.getDatabasePath(CoreFactLedger.DB);
        var cgmFile=fixture.getDatabasePath(WorkingCgmStore.DB);
        // The second process must find both databases before the Activity can run its idempotent writer.
        check(coldReopen ? factsFile.isFile() && cgmFile.isFile() : !factsFile.exists() && !cgmFile.exists(),
            "Unexpected fixture DB state before real Activity start");
        var persisted=coldReopen?launcherReceipts(context):null;
        var screen=startActivitySync(launch);
        java.util.List<CoreFactLedger.Receipt> first;
        try {
            awaitLauncher(screen);
            first=launcherReceipts(context);
            if(coldReopen)check(first.equals(persisted),"Cold launch retains the receipts already on disk");
            final Throwable[] failure={null};
            runOnMainSync(()->{
                try{
                    var content=(android.view.ViewGroup)screen.findViewById(android.R.id.content);
                    var scroll=(android.widget.ScrollView)content.getChildAt(0);
                    var body=(android.widget.LinearLayout)scroll.getChildAt(0);
                    var title=(android.widget.TextView)body.getChildAt(0);
                    var nativeTimeline=(WorkingJournalTimelineView)body.getChildAt(2);
                    var gaps=(android.widget.TextView)nativeTimeline.getChildAt(2);
                    var facts=(android.widget.LinearLayout)nativeTimeline.getChildAt(3);
                    var nutrition=(android.widget.TextView)nativeTimeline.getChildAt(4);
                    var confirmed=nutrition.getText().toString();
                    check(confirmed.contains("Углеводы: неизвестно в 1 из 1"),
                        "Launcher does not promote a known catalogue field to a complete total");
                    check(TestTimelineUi.TITLE.contentEquals(title.getText())
                        && gaps.getText().toString().contains("пропуски 1; конфликт времени 1")
                        && facts.getChildCount()==2,"Actual launcher shows the deterministic samples, ignores extra inputs");
                }catch(RuntimeException|AssertionError e){failure[0]=e;}
            });
            if(failure[0]!=null)throw new AssertionError("Activity entry-point scenario failed",failure[0]);
            verifyLiveSourceRefresh(screen,fixture);
            check(first.equals(launcherReceipts(context)),"SQLite refresh keeps exact original receipts");
            verifyLauncherCorrection(screen,fixture,first,coldReopen);
            check(first.equals(launcherReceipts(context)),"A synthetic correction leaves original receipts unchanged");
        }finally{runOnMainSync(screen::finish);}
        return first;
    }

    private static String launcherFingerprint(java.util.List<CoreFactLedger.Receipt> receipts) throws Exception {
        var material=new StringBuilder();
        for(var receipt:receipts)material.append(receipt.factId()).append(':').append(receipt.revision())
            .append(':').append(receipt.digest()).append('\n');
        var hash=java.security.MessageDigest.getInstance("SHA-256").digest(
            material.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var text=new StringBuilder(64);
        for(byte b:hash){text.append(Character.forDigit((b>>4)&15,16));text.append(Character.forDigit(b&15,16));}
        return text.toString();
    }

    @Override public void onStart(){
        var context=getTargetContext();var result=new Bundle();
        try {
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),
                "Disposable API 36 only");
            String phase=arguments.getString("launcher_phase","seed");
            check(phase.equals("seed") || phase.equals("reopen"),"Unexpected launcher phase");
            int runningPid=android.os.Process.myPid();
            if(phase.equals("reopen")){
                String priorPid=arguments.getString("prior_pid","");
                String priorFingerprint=arguments.getString("prior_fingerprint","");
                check(priorPid.matches("[1-9][0-9]*") && !priorPid.equals(Integer.toString(runningPid))
                    && priorFingerprint.matches("[0-9a-f]{64}"),"Cold reopen expects a different PID and seed fingerprint");
                String fingerprint=launcherFingerprint(verifyTimelineLauncher(context,true));
                check(priorFingerprint.equals(fingerprint),"Cold process preserved the exact original receipt pair");
                result.putString("launcher_pid",Integer.toString(runningPid));
                result.putString("launcher_fingerprint",fingerprint);
                result.putString("cold_launcher","PASS: different process; both dedicated SQLite files existed before launch; exact linked receipts and confirmed totals persisted without duplicates");
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);
                return;
            }
            var exact=new WorkingCgmStore.Source("fixture.source","fixture.data","a".repeat(64),10,"fixture-release-10","1".repeat(64));
            var wrong=new WorkingCgmStore.Source("fixture.source","fixture.data","b".repeat(64),10,"fixture-release-10","1".repeat(64));
            var mg=WorkingCgmStore.Unit.MG_DL;var mmol=WorkingCgmStore.Unit.MMOL_L;
            try(var store=new WorkingCgmStore(context)){
                check(project(store,"chart",Optional.of(exact),16).status()==WorkingCgmProjection.Status.NO_LOCAL_ROWS,"No sample by default");
                store.remember("chart",exact,row("before","90",mg,999));
                store.remember("chart",exact,row("a","108",mg,1000));
                store.remember("chart",exact,row("b","6.25",mmol,2000));
                store.remember("chart",exact,row("c","6.1",mmol,5000));
                store.remember("chart",exact,row("d","6.2",mmol,5100));
                store.remember("chart",exact,row("e","6.3",mmol,5100));
                store.remember("chart",exact,row("f","6.4",mmol,6500));
                store.remember("chart",exact,row("after","99",mg,8000));
            }
            try(var store=new WorkingCgmStore(context)){
                var unapproved=project(store,"chart",Optional.empty(),16);
                check(unapproved.status()==WorkingCgmProjection.Status.SOURCE_NOT_APPROVED && unapproved.graph().isEmpty(),"No chart from unapproved history");
                check(project(store,"chart",Optional.of(wrong),16).graph().isEmpty(),"Changed signer excluded");
                check(project(store,"foreign",Optional.of(exact),16).graph().isEmpty(),"Foreign owner excluded");
                var bounded=project(store,"chart",Optional.of(exact),2);
                check(bounded.status()==WorkingCgmProjection.Status.WINDOW_TOO_DENSE && bounded.graph().isEmpty(),"No chart cut through a conflicting timestamp");
                var r=project(store,"chart",Optional.of(exact),6);
                var chart=r.graph().orElseThrow();
                check(r.status()==WorkingCgmProjection.Status.LOCAL_ROWS && !chart.historyProven(),"Local rows never prove completeness");
                check(chart.segments().stream().map(java.util.List::size).toList().equals(java.util.List.of(2,1,1)),"Split missing and conflicting intervals");
                check(chart.gaps().get(0).reason().equals("MISSING_INTERVAL")
                    && chart.gaps().get(1).reason().equals("TIMESTAMP_CONFLICT"),"Different gap reasons");
                check(chart.segments().get(0).get(0).mmolL().compareTo(new BigDecimal("6"))==0
                    && chart.segments().get(0).get(1).mmolL().equals(new BigDecimal("6.25")),"Existing versioned conversion only once");
                check(chart.latest().measured().equals(Instant.ofEpochMilli(6500))
                    && chart.latest().freshness()==CgmIntake.Freshness.STALE,"Late arrival not mistaken for freshness");
                check(store.window("chart",exact,1000,2000,2).samples().get(0).raw().equals(new BigDecimal("108")),"Original value not rewritten");
                var atCap=new java.util.ArrayList<WorkingCgmStore.Sample>();
                for(int n=0;n<256;n++)atCap.add(row("cap-"+n,"6",mmol,1000+10*n));
                check(store.rememberBatch("cap",exact,atCap).inserted()==256,"Test batch at real cap");
                var exactCap=project(store,"cap",Optional.of(exact),256);
                check(exactCap.status()==WorkingCgmProjection.Status.LOCAL_ROWS
                    && exactCap.graph().orElseThrow().segments().stream().mapToInt(java.util.List::size).sum()==256,
                    "Exactly 256 rows are rendered without claiming upstream coverage");
                store.remember("cap",exact,row("cap-overflow","7",mmol,3550));
                var overCap=project(store,"cap",Optional.of(exact),256);
                check(overCap.status()==WorkingCgmProjection.Status.WINDOW_TOO_DENSE && overCap.graph().isEmpty(),
                    "257th row including a cut timestamp suppresses the entire graph");
            }
            verifyJournalJoin(context);
            verifyPinnedFoodTotals(context);
            verifyAllUnusableTimeline(context);
            verifyElapsedCalendarTimeline(context);
            result.putString("elapsed","PASS: calendar accounting fence, exact/fractional elapsed CGM cutoff and native future-window state");
            result.putString("unusable","PASS: all-unusable SQLite CGM; conflict/invalid counts only; no readings; confirmed rows remain");
            result.putString("nutrition","PASS: pinned confirmed food totals; explicit zero, missing, no meals, correction and CGM independence");
            result.putString("pagination","PASS: pinned real SQLite pages, sparse cursor, replay/scope/revision/correction rejection, exact cap");
            var receipts=verifyTimelineLauncher(context,false);
            result.putString("launcher_pid",Integer.toString(runningPid));
            result.putString("launcher_fingerprint",launcherFingerprint(receipts));
            result.putString("launcher","PASS: no permissions; TEST launcher seeded its own SQLite; both toggles retained exact original linked receipts");
            result.putString("source_refresh","PASS: SQLite exact source re-admitted; wrong release/signer withheld; same-turn revoke discarded stale callback; facts and totals preserved");
            result.putString("correction","PASS: cancel no-op; native preview/confirm changed only one synthetic manual portion once; stale/replay denied; original receipts and CGM unchanged");
            result.putString("result","PASS");
            result.putString("detail","SQLite to graph: exact scope and units, half-open window, gaps and stale report, 256 exact; 257 no chart after truncation or without independent history approval; same owner/window joins synthetic CGM with receipt-backed meal and linked injection without mutating CORE; native timeline renders gap reasons and no bridge");
            finish(Activity.RESULT_OK,result);
        }catch(Exception|AssertionError e){
            result.putString("result","FAIL");result.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
