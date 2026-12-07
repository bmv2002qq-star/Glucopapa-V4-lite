package org.glukopapa.v4.lite.m01;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only journal screen. Concrete host supplies locally paired CORE, never Intent input. */
public abstract class WorkingJournalActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LocalDate day;
    private ZoneId zone;
    private static final int VISIBLE_LIMIT=120;
    private LinearLayout rows;
    private ScrollView scroll;
    private TextView heading,status;
    private Button more;
    private boolean visible,busy;
    private long generation;
    private String cursor;
    private Pairing displayed;
    private long count;
    private WorkingJournalClient.Row last;
    record Pairing(WorkingJournalClient.Endpoint core,String profile) {}
    abstract Pairing pairing();
    LocalDate initialDay() { return LocalDate.now(); }
    ZoneId displayZone() { return ZoneId.systemDefault(); }
    int pageSize() { return 30; }
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm:ss");

    @Override public final void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        day=initialDay();
        if(state!=null) {
            try { day=LocalDate.parse(state.getString("day",day.toString())); }
            catch(java.time.DateTimeException ignored) { day=initialDay(); }
        }
        zone=displayZone();
        var layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        layout.setPadding(pad,pad,pad,pad);
        layout.setOnApplyWindowInsetsListener((view,insets)->{
            var bars=insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);
            return insets;
        });
        heading=new TextView(this); heading.setTextSize(22); layout.addView(heading);
        var nav=new LinearLayout(this); layout.addView(nav);
        button(nav,"Предыдущий день",()->{day=day.minusDays(1);load(false);});
        button(nav,"Дата",()->new DatePickerDialog(this,(p,y,m,d)->{day=LocalDate.of(y,m+1,d);load(false);},
            day.getYear(),day.getMonthValue()-1,day.getDayOfMonth()).show());
        button(nav,"Следующий день",()->{day=day.plusDays(1);load(false);});
        button(layout,"Обновить",()->load(false));
        status=new TextView(this); status.setTag("journal-status"); layout.addView(status);
        scroll=new ScrollView(this);
        rows=new LinearLayout(this); rows.setTag("journal-rows"); rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows); layout.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        more=button(layout,"Следующая страница",()->load(true)); more.setTag("journal-more");
        setContentView(layout);
        layout.requestApplyInsets();
    }

    private Button button(LinearLayout parent,String title,Runnable action) {
        var b=new Button(this); b.setText(title); b.setOnClickListener(v->action.run()); parent.addView(b); return b;
    }

    @Override protected final void onStart() { super.onStart(); visible=true; load(false); }
    @Override protected final void onStop() {
        visible=false; generation++; busy=false; displayed=null; clearPages(); status.setText("");
        super.onStop();
    }
    @Override protected final void onSaveInstanceState(Bundle out) { out.putString("day",day.toString()); super.onSaveInstanceState(out); }
    @Override protected final void onDestroy() { worker.shutdownNow(); super.onDestroy(); }

    private void load(boolean append) {
        if (!visible || (append && (busy || cursor==null))) return;
        long request=++generation;
        Pairing paired=pairing();
        if(!append || !java.util.Objects.equals(displayed,paired))clearPages();
        displayed=paired;
        more.setEnabled(false);
        heading.setText("Журнал · "+day);
        if(paired==null) {
            clearPages(); busy=false;
            status.setText("Журнал не подключён к CORE.");
            return;
        }
        var start=day.atStartOfDay(zone).toInstant();
        var end=day.plusDays(1).atStartOfDay(zone).toInstant();
        var token=cursor;
        if (!start.isBefore(end)) { busy=false; status.setText("Этот день недоступен в выбранном часовом поясе."); return; }
        busy=true;
        status.setText("Чтение журнала…");
        worker.execute(()->{
            var page=WorkingJournalClient.read(this,paired.core(),paired.profile(),start,end,pageSize(),token);
            runOnUiThread(()->{
                if(!visible || isFinishing() || request!=generation) return;
                if(!paired.equals(pairing())) {
                    clearPages(); busy=false;
                    status.setText("Профиль изменился. Обновите журнал."); return;
                }
                show(page);
            });
        });
    }

    private void clearPages(){
        cursor=null;last=null;count=0;
        rows.removeAllViews();scroll.scrollTo(0,0);
    }

    private void show(WorkingJournalClient.Page page) {
        busy=false;
        if(page.state()!=WorkingJournalClient.State.OK) {
            clearPages();
            status.setText(switch(page.state()) {
                case DENIED -> "Нет доступа к журналу.";
                case RESTART -> "Журнал изменился. Нажмите «Обновить».";
                default -> "Журнал недоступен. Проверьте CORE.";
            });
            return;
        }
        if(last!=null && !page.rows().isEmpty()){
            var first=page.rows().get(0);
            int order=last.occurred().compareTo(first.occurred());
            if(order>0 || (order==0 && last.id().compareTo(first.id())>=0)){
                clearPages();status.setText("Порядок записей изменился. Нажмите «Обновить».");return;
            }
        }
        int trim=Math.max(0,rows.getChildCount()+page.rows().size()-VISIBLE_LIMIT);
        if(trim>0)rows.removeViews(0,trim);
        int firstNew=rows.getChildCount();
        for(var row:page.rows()) {
            var label=new TextView(this);
            label.setText(TIME.format(row.occurred().atZone(zone))+" · "+(row.kind()==WorkingJournalClient.Kind.MEAL?"Еда":"Инъекция"));
            label.setTextSize(18);
            rows.addView(label);
            ++count;last=row;
        }
        cursor=page.next();
        int shown=rows.getChildCount();
        if(count>shown){
            status.setText("Загружено: "+count+". На экране записи "+(count-shown+1)+"–"+count+".");
            if(firstNew<shown){
                var node=rows.getChildAt(firstNew);
                scroll.post(()->{if(visible && node.getParent()==rows)scroll.scrollTo(0,node.getTop());});
            }
        } else status.setText(count==0?"Нет записей за этот день.":"Показано записей: "+count);
        more.setEnabled(cursor!=null);
    }
}
