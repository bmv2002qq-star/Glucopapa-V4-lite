package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.chart.CgmChart;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Launcher for the isolated emulator probe. All content is generated in memory. */
public final class TestTimelineUi {
    public static final String TITLE="TEST M01 · Только вымышленные данные";
    private static final String PROFILE="launcher-fixture";
    private static final Instant START=Instant.parse("2040-01-01T12:00:00Z");
    private static final Instant END=START.plusSeconds(90);
    private static final WorkingCgmStore.Source PIN=new WorkingCgmStore.Source("fixture.source",
        "fixture.data","a".repeat(64),10,"fixture-release-10","1".repeat(64));
    private final ScrollView scroll;
    private final WorkingJournalTimelineView timeline;
    private final Button toggle;
    private boolean showCgm;

    public TestTimelineUi(Context context,boolean showCgm){
        this.showCgm=showCgm;
        scroll=new ScrollView(context);
        var root=new LinearLayout(context);root.setOrientation(LinearLayout.VERTICAL);
        var margin=Math.round(16*context.getResources().getDisplayMetrics().density);
        root.setPadding(margin,margin,margin,margin);
        var headline=new TextView(context);headline.setText(TITLE);headline.setTextSize(20);
        root.addView(headline);
        toggle=new Button(context);root.addView(toggle);
        timeline=new WorkingJournalTimelineView(context);root.addView(timeline);
        scroll.addView(root);
        toggle.setOnClickListener(v->{this.showCgm=!this.showCgm;render();});
        render();
    }

    public View view(){return scroll;}
    public boolean showsCgm(){return showCgm;}

    private void render(){
        toggle.setText(showCgm?"Показать без допуска CGM":"Вернуть испытательный CGM");
        var request=new WorkingCgmProjection.Request(PROFILE,showCgm?Optional.of(PIN):Optional.empty(),START,END);
        var graph=showCgm?Optional.of(fixtureGraph()):Optional.<CgmChart.Graph>empty();
        var projection=new WorkingCgmProjection.Result(showCgm?WorkingCgmProjection.Status.LOCAL_ROWS
            :WorkingCgmProjection.Status.SOURCE_NOT_APPROVED,graph,request);
        var rows=new ArrayList<WorkingJournalTimeline.Row>();
        var mealId="11111111-1111-4111-8111-111111111111";
        var mealTime=START.plusSeconds(25);
        var meal=new FactCodec.Meal(List.of(new FactCodec.MealLine("fixture-row",mealId,
            "fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null))),null);
        rows.add(new WorkingJournalTimeline.Row(mealTime,WorkingJournalTimeline.Lane.CONFIRMED_MEAL,mealId,
            Optional.of(new WorkingJournalReader.Fact(mealId,1,mealTime,mealTime,new WorkingFactPayload.MealFact(meal))),Optional.empty()));
        var shotId="fixture-injection";
        var shotTime=START.plusSeconds(40);
        // Fixed synthetic accounting record only; never displayed as a dose or used in a calculation.
        var shot=new FactCodec.Injection("fixture-medication",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,
            mealId);
        rows.add(new WorkingJournalTimeline.Row(shotTime,WorkingJournalTimeline.Lane.CONFIRMED_INJECTION,shotId,
            Optional.of(new WorkingJournalReader.Fact(shotId,2,shotTime,shotTime,new WorkingFactPayload.InjectionFact(shot))),Optional.empty()));
        graph.ifPresent(g->g.segments().forEach(segment->segment.forEach(point->
            rows.add(new WorkingJournalTimeline.Row(point.measured(),WorkingJournalTimeline.Lane.LOCAL_CGM,
                point.eventId(),Optional.empty(),Optional.of(point))))));
        rows.sort(Comparator.comparing(WorkingJournalTimeline.Row::when).thenComparing(WorkingJournalTimeline.Row::lane));
        timeline.show(new WorkingJournalTimeline.Result(WorkingJournalTimeline.Status.OK,Optional.of(projection),rows),request);
    }

    private static CgmChart.Graph fixtureGraph(){
        var source=new CgmIntake.Source(PROFILE,"approved-local-history",true);
        var intake=new CgmIntake(Duration.ZERO);
        var rows=new ArrayList<CgmIntake.Reading>();
        int[] seconds={0,8,34,40,45,45,65,70};
        int[] values={108,108,126,126,126,144,126,126};
        for(int i=0;i<seconds.length;i++){
            var at=START.plusSeconds(seconds[i]);
            var raw=new CgmIntake.Raw("fixture-"+i,BigDecimal.valueOf(values[i]),CgmIntake.Unit.MG_DL,at,null);
            rows.add(intake.normalize(source,raw,at.plusMillis(500)));
        }
        return CgmChart.project(PROFILE,source.id(),START,END,END,Duration.ofSeconds(15),Duration.ofMinutes(2),rows);
    }
}
