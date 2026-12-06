package org.glukopapa.v4.lite.g0.core;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import android.view.View;
import android.graphics.*;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;
import java.util.concurrent.*;
import org.glukopapa.v4.lite.chart.CgmChart;
import org.glukopapa.v4.lite.cgm.CgmIntake;

/** Read-only TEST dashboard: no generated glucose points, no predictions, no treatment. */
public final class CgmDashboardActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private TextView summary,periodLabel;
    private Plot plot;
    private Spinner sources;
    private LocalDate date;
    private long generation;
    private boolean visible;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        String initial=getIntent().getStringExtra("day");
        date=b==null?(initial==null?LocalDate.now():LocalDate.parse(initial)):LocalDate.parse(b.getString("day"));
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(20,20,20,20);
        var header=new TextView(this);header.setText("CGM — испытательная история");header.setTextSize(23);root.addView(header);
        periodLabel=new TextView(this);root.addView(periodLabel);
        var nav=new LinearLayout(this);root.addView(nav);
        button(nav,"◀",()->{date=date.minusDays(1);load();});
        button(nav,"Дата",()->new android.app.DatePickerDialog(this,(v,y,m,day)->{date=LocalDate.of(y,m+1,day);load();},date.getYear(),date.getMonthValue()-1,date.getDayOfMonth()).show());
        button(nav,"▶",()->{date=date.plusDays(1);load();});
        sources=new Spinner(this);sources.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"synthetic-a","synthetic-b"}));root.addView(sources);
        if(b!=null)sources.setSelection(b.getInt("source",0));
        sources.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){if(visible)load();}
            public void onNothingSelected(android.widget.AdapterView<?> p){}
        });
        button(root,"Обновить",this::load);
        summary=new TextView(this);summary.setPadding(0,12,0,12);root.addView(summary);
        plot=new Plot(this);root.addView(plot,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
    }
    private void button(LinearLayout p,String text,Runnable r){var b=new Button(this);b.setText(text);b.setOnClickListener(v->r.run());p.addView(b);}
    @Override protected void onStart(){super.onStart();visible=true;load();}
    @Override protected void onStop(){visible=false;generation++;summary.setText("");plot.clear();super.onStop();}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle b){b.putString("day",date.toString());b.putInt("source",sources.getSelectedItemPosition());super.onSaveInstanceState(b);}
    private void load(){
        if(!visible)return;
        long ticket=++generation;var selected=date;String source=sources.getSelectedItem().toString();var zone=ZoneId.systemDefault();
        periodLabel.setText(selected+" · "+zone);summary.setText("Чтение CGM…");plot.clear();
        worker.execute(()->{
            try{
                if(!getDatabasePath(TypedFixtureStore.DB).isFile())throw new IllegalStateException("Fixture unavailable");
                Instant now=Instant.now(),start=selected.atStartOfDay(zone).toInstant(),end=selected.plusDays(1).atStartOfDay(zone).toInstant();
                if(end.isAfter(now))end=now;
                if(!start.isBefore(end))throw new IllegalArgumentException("Future period");
                var store=new TypedFixtureStore(this);
                UnifiedFixture.Snapshot snapshot;
                try(store){snapshot=new UnifiedFixture(store).current("synthetic-p1");}
                var graph=CgmChart.project("synthetic-p1",source,start,end,now,Duration.ofMinutes(10),Duration.ofMinutes(5),
                    snapshot.cgm().stream().map(UnifiedFixture.CgmEntry::reading).toList());
                final Instant last=end;
                runOnUiThread(()->{
                    if(!visible||ticket!=generation||isFinishing())return;
                    plot.set(graph,start,last);
                    var latest=graph.latest();
                    String label=latest==null?"Нет измерений за период":latest.mmolL()==null?"Последняя запись без достоверного значения":
                        latest.mmolL().stripTrailingZeros().toPlainString()+" ммоль/л · "+latest.freshness().name();
                    summary.setText("Только синтетические данные · полнота истории не подтверждена\nРевизия "+snapshot.revision()+" · Эпоха "+snapshot.epoch()+" · "+source+"\n"+label+
                        "\nТочек: "+graph.segments().stream().mapToInt(List::size).sum()+" · разрывов: "+graph.gaps().size());
                });
            }catch(Exception e){runOnUiThread(()->{if(visible&&ticket==generation&&!isFinishing()){plot.clear();summary.setText("CGM недоступен. Нет подтверждённых данных.");}});}
        });
    }
    static final class Plot extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private CgmChart.Graph graph;private Instant start,end;
        Plot(android.content.Context c){super(c);setContentDescription("Исторический график CGM");}
        void clear(){graph=null;invalidate();}
        void set(CgmChart.Graph g,Instant a,Instant b){graph=g;start=a;end=b;invalidate();}
        int points(){return graph==null?0:graph.segments().stream().mapToInt(List::size).sum();}
        int gaps(){return graph==null?0:graph.gaps().size();}
        int segments(){return graph==null?0:graph.segments().size();}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            if(graph==null||getWidth()<100||getHeight()<100)return;
            float left=65,right=getWidth()-16,top=22,bottom=getHeight()-38;
            double high=15;
            for(var seg:graph.segments())for(var point:seg)high=Math.max(high,point.mmolL().doubleValue());
            p.setTextSize(24);p.setStrokeWidth(1);
            for(int i=0;i<=5;i++){
                float y=bottom-(bottom-top)*i/5f;p.setColor(Color.LTGRAY);c.drawLine(left,y,right,y,p);
                p.setColor(Color.DKGRAY);c.drawText(String.format(java.util.Locale.ROOT,"%.1f",high*i/5),0,y,p);
            }
            long seconds=Math.max(1,Duration.between(start,end).toMillis());
            p.setStrokeWidth(3);
            for(var seg:graph.segments()){
                float px=0,py=0;boolean first=true;
                for(var point:seg){
                    float x=left+(right-left)*(float)((double)Duration.between(start,point.measured()).toMillis()/seconds);
                    float y=bottom-(bottom-top)*(float)(point.mmolL().doubleValue()/high);
                    p.setColor(Color.rgb(0,120,130));if(!first)c.drawLine(px,py,x,y,p);
                    c.drawCircle(x,y,5,p);px=x;py=y;first=false;
                }
            }
            p.setColor(Color.DKGRAY);p.setTextSize(20);c.drawText("Время →",left,bottom+30,p);
        }
    }
}
