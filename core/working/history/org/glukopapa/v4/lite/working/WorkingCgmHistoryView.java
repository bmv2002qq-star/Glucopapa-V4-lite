package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.chart.CgmChart;

/** A read-only native chart. The containing screen owns authentication and loads the data off the UI thread. */
final class WorkingCgmHistoryView extends View {
    private static final String TITLE="История CGM";
    private final Paint axes=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
    private CgmChart.Graph graph;
    private Instant start,end;

    WorkingCgmHistoryView(Context context){
        super(context);
        axes.setColor(Color.GRAY);
        line.setColor(Color.rgb(0,120,130));line.setStrokeWidth(4);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        clearHistory();
    }

    void showHistory(WorkingCgmProjection.Result result,WorkingCgmProjection.Request expected){
        clearHistory();
        Objects.requireNonNull(result);Objects.requireNonNull(expected);
        var received=result.request();
        // A delayed response for different bounds must not be drawn in the new period.
        if(!expected.start().equals(received.start()) || !expected.end().equals(received.end())){
            setContentDescription(TITLE+". История для этого периода не загружена.");
            return;
        }
        if(!expected.equals(received)){
            setContentDescription(TITLE+". Источник или профиль изменился. История не загружена.");
            return;
        }
        switch(result.status()){
            case NO_ELAPSED_WINDOW -> setContentDescription(TITLE+". В выбранном периоде ещё нет прошедшего времени.");
            case SOURCE_NOT_APPROVED -> setContentDescription(TITLE+". Источник истории не подтверждён.");
            case NO_LOCAL_ROWS -> setContentDescription(TITLE+". Нет локальных записей за период.");
            case LOCAL_ROWS_UNUSABLE -> setContentDescription(TITLE+". Записи есть, но ни одна не пригодна для отображения.");
            case WINDOW_TOO_DENSE -> setContentDescription(TITLE+". Слишком много записей. Сократите период.");
            case LOCAL_ROWS -> {
                graph=result.graph().orElseThrow();start=received.start();end=received.end();
                var recent=graph.latest();
                String latestStatus=recent==null ? " Последняя запись недоступна."
                    : recent.quality()!=CgmIntake.Quality.VALID || recent.mmolL()==null
                        ? " Последняя запись непригодна. На графике только более ранние точки."
                    : recent.freshness()==CgmIntake.Freshness.STALE ? " Последнее показание устарело." : "";
                int n=graph.segments().stream().mapToInt(List::size).sum();
                setContentDescription(TITLE+". Точек: "+n+". Разрывов: "+graph.gaps().size()
                    +". Полнота истории не подтверждена."+latestStatus);
            }
        }
        if(result.elapsedEnd().isPresent())
            setContentDescription(getContentDescription()+ " Проверена только прошедшая часть периода.");
        invalidate();
    }

    void clearHistory(){
        graph=null;start=null;end=null;
        setContentDescription(TITLE+". Нет данных для отображения.");
        invalidate();
    }

    @Override protected void onDetachedFromWindow(){clearHistory();super.onDetachedFromWindow();}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        if(graph==null || getWidth()<100 || getHeight()<100 || graph.segments().isEmpty())return;
        float left=getWidth()*.12f,right=getWidth()*.96f,top=getHeight()*.06f,bottom=getHeight()*.88f;
        double high=10;
        for(var part:graph.segments())for(var p:part)high=Math.max(high,p.mmolL().doubleValue());
        double range=Duration.between(start,end).toMillis();
        if(range<=0)return;
        canvas.drawLine(left,top,left,bottom,axes);
        canvas.drawLine(left,bottom,right,bottom,axes);
        for(var part:graph.segments()){
            boolean first=true;float px=0,py=0;
            for(var p:part){
                float x=left+(right-left)*(float)(Duration.between(start,p.measured()).toMillis()/range);
                float y=bottom-(bottom-top)*(float)(p.mmolL().doubleValue()/high);
                if(!first)canvas.drawLine(px,py,x,y,line);
                canvas.drawCircle(x,y,5,line);
                px=x;py=y;first=false;
            }
        }
    }
}
