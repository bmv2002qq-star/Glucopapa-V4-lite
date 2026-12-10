package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/** Native read-only timeline, compiled into isolated TEST history builds only. */
final class WorkingJournalTimelineView extends LinearLayout {
    private static final DateTimeFormatter UTC=DateTimeFormatter.ofPattern("HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);
    private final TextView status,gapSummary,foodSummary;
    private final WorkingCgmHistoryView chart;
    private final LinearLayout events;

    WorkingJournalTimelineView(Context context){
        super(context);setOrientation(VERTICAL);
        status=new TextView(context);
        chart=new WorkingCgmHistoryView(context);
        gapSummary=new TextView(context);
        foodSummary=new TextView(context);
        events=new LinearLayout(context);events.setOrientation(VERTICAL);
        addView(status);
        addView(chart,new LayoutParams(LayoutParams.MATCH_PARENT,Math.round(168*getResources().getDisplayMetrics().density)));
        addView(gapSummary);addView(events);addView(foodSummary);
        reset();
    }

    void show(WorkingJournalTimeline.Result timeline,WorkingCgmProjection.Request expected){
        reset();Objects.requireNonNull(timeline);Objects.requireNonNull(expected);
        var projected=timeline.cgmProjection();
        if(timeline.status()!=WorkingJournalTimeline.Status.OK || projected.isEmpty()
                || !expected.equals(projected.get().request())){
            status.setText("Испытательная шкала: период или профиль недоступен.");
            return;
        }
        status.setText("Испытательная шкала: локальный CGM, еда и инъекции. Не для лечения.");
        chart.showHistory(projected.get(),expected);
        var cg=projected.get();
        if(cg.graph().isPresent() || cg.status()==WorkingCgmProjection.Status.LOCAL_ROWS_UNUSABLE){
            var counts=cg.qualityCounts();
            var prefix=cg.graph().isEmpty()?"Все локальные точки CGM непригодны. ":"";
            gapSummary.setText(prefix+"Разрывы CGM: пропуски "+counts.missing()+"; конфликт времени "
                +counts.conflicting()+"; непригодные точки "+counts.unusable()+"."
                +(cg.elapsedEnd().isPresent()?" Проверена только прошедшая часть периода.":""));
        }else{
            gapSummary.setText(chart.getContentDescription());
        }
        foodSummary.setText(formatFood(timeline.foodTotals()));
        for(var row:timeline.rows()){
            if(row.lane()==WorkingJournalTimeline.Lane.LOCAL_CGM)continue;
            var label=new TextView(getContext());
            var kind=row.lane()==WorkingJournalTimeline.Lane.CONFIRMED_MEAL
                ?"Подтверждённая еда":"Подтверждённая инъекция";
            label.setText(kind+" · "+UTC.format(row.when()));
            events.addView(label);
        }
    }

    private static String formatFood(WorkingJournalTimeline.FoodTotals totals){
        return switch(totals.status()){
            case NO_CONFIRMED_MEALS -> "Питание за период: подтверждённых записей нет.";
            case TOO_MANY -> "Питание за период: слишком много записей для точной сводки.";
            case UNAVAILABLE -> "Питание за период: точная сводка недоступна.";
            case REPORTED -> {
                var data=totals.reported().orElseThrow();
                var missing=data.missing();
                yield "Подтверждённое питание: "+data.meals()+" зап.\n"
                    +"Углеводы: "+metric(data.carbs(),missing.carbs(),data.meals(),"г")+"\n"
                    +"Белки: "+metric(data.protein(),missing.protein(),data.meals(),"г")+"\n"
                    +"Жиры: "+metric(data.fat(),missing.fat(),data.meals(),"г")+"\n"
                    +"Энергия: "+metric(data.energy(),missing.energy(),data.meals(),"ккал");
            }
        };
    }

    private static String metric(java.math.BigDecimal total,int missing,int meals,String unit){
        if(total==null)return "неизвестно в "+missing+" из "+meals+" зап.";
        return total.stripTrailingZeros().toPlainString()+" "+unit;
    }

    private void reset(){
        chart.clearHistory();events.removeAllViews();
        status.setText("Испытательная шкала: нет данных.");gapSummary.setText("");foodSummary.setText("");
    }
}
