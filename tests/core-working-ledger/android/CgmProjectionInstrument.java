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
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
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
            var partial=WorkingJournalTimeline.read(reader,scope,new WorkingJournalReader.Query(start,end,1),
                store,Optional.of(source),end,Duration.ofMinutes(1),Duration.ofMinutes(2),10);
            check(partial.status()==WorkingJournalTimeline.Status.FACT_WINDOW_INCOMPLETE && partial.rows().isEmpty(),
                "A partial page does not publish a mixed timeline");
            var stale=WorkingJournalTimeline.read(reader,new WorkingJournalReader.ReadScope(profile,1),query,
                store,Optional.of(source),end,Duration.ofMinutes(1),Duration.ofMinutes(2),10);
            check(stale.status()==WorkingJournalTimeline.Status.FACTS_UNAVAILABLE && stale.rows().isEmpty(),
                "A stale ledger epoch cannot carry CGM rows across the fence");
            var after=reader.page(scope,query,null);
            check(after.revision()==facts.revision() && after.correctionSequence()==facts.correctionSequence()
                && after.facts().equals(facts.facts()),"Joined display did not change the facts or the journal head");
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
    private void verifyTimelineLauncher(android.content.Context context) throws Exception {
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
        var screen=startActivitySync(launch);
        try {
            waitForIdleSync();
            final Throwable[] failure={null};
            runOnMainSync(()->{
                try{
                    var content=(android.view.ViewGroup)screen.findViewById(android.R.id.content);
                    var scroll=(android.widget.ScrollView)content.getChildAt(0);
                    var body=(android.widget.LinearLayout)scroll.getChildAt(0);
                    var title=(android.widget.TextView)body.getChildAt(0);
                    var button=(android.widget.Button)body.getChildAt(1);
                    var nativeTimeline=(WorkingJournalTimelineView)body.getChildAt(2);
                    var gaps=(android.widget.TextView)nativeTimeline.getChildAt(2);
                    var facts=(android.widget.LinearLayout)nativeTimeline.getChildAt(3);
                    check(TestTimelineUi.TITLE.contentEquals(title.getText())
                        && gaps.getText().toString().contains("пропуски 1; конфликт времени 1")
                        && facts.getChildCount()==2,"Actual launcher shows the deterministic samples, ignores extra inputs");
                    check(button.performClick()
                        && !gaps.getText().toString().contains("пропуски 1")
                        && facts.getChildCount()==2,"Toggle hides unapproved CGM without clearing accounting rows");
                    check(button.performClick()
                        && gaps.getText().toString().contains("пропуски 1; конфликт времени 1")
                        && facts.getChildCount()==2,"Toggle recovers deterministic fixture view without duplicate rows");
                }catch(RuntimeException|AssertionError e){failure[0]=e;}
            });
            if(failure[0]!=null)throw new AssertionError("Activity entry-point scenario failed",failure[0]);
        }finally{runOnMainSync(screen::finish);}
    }

    @Override public void onStart(){
        var context=getTargetContext();var result=new Bundle();
        try {
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),
                "Disposable API 36 only");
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
            verifyTimelineLauncher(context);
            result.putString("launcher","PASS: no permissions; actual TEST launcher ignored extras; synthetic CGM toggle preserved exactly two accounting rows");
            result.putString("result","PASS");
            result.putString("detail","SQLite to graph: exact scope and units, half-open window, gaps and stale report, 256 exact; 257 no chart after truncation or without independent history approval; same owner/window joins synthetic CGM with receipt-backed meal and linked injection without mutating CORE; native timeline renders gap reasons and no bridge");
            finish(Activity.RESULT_OK,result);
        }catch(Exception|AssertionError e){
            result.putString("result","FAIL");result.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
