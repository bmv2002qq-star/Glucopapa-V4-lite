package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.widget.*;
import android.view.ViewGroup;
import java.time.*;
import java.util.concurrent.*;
import org.glukopapa.v4.lite.journal.JournalReport.Period;

/** Debug-only read-only history. No real data or treatment controls. */
public final class JournalActivity extends Activity {
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private LocalDate date;
    private TextView heading,status;
    private LinearLayout rows;
    private long generation;
    private boolean visible;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        // Activity is non-exported, optional initial date is local navigation, never a write.
        String initial=getIntent().getStringExtra("day");
        date=state==null?(initial==null?LocalDate.now():LocalDate.parse(initial)):
            LocalDate.parse(state.getString("day",LocalDate.now().toString()));
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(24,24,24,24);
        heading=new TextView(this);heading.setTextSize(23);root.addView(heading);
        LinearLayout nav=new LinearLayout(this);root.addView(nav);
        button(nav,"◀",()->{date=date.minusDays(1);load();});
        button(nav,"Дата",()->new DatePickerDialog(this,(picker,y,m,d)->{date=LocalDate.of(y,m+1,d);load();},
            date.getYear(),date.getMonthValue()-1,date.getDayOfMonth()).show());
        button(nav,"▶",()->{date=date.plusDays(1);load();});
        button(root,"Обновить",this::load);
        status=new TextView(this);status.setPadding(0,16,0,16);root.addView(status);
        ScrollView scroll=new ScrollView(this);rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);scroll.addView(rows);
        root.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        setContentView(root);
    }
    private void button(LinearLayout parent,String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setOnClickListener(v->action.run());parent.addView(b);
    }
    @Override protected void onStart(){super.onStart();visible=true;load();}
    @Override protected void onStop(){visible=false;generation++;rows.removeAllViews();status.setText("");super.onStop();}
    @Override protected void onDestroy(){executor.shutdownNow();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle b){b.putString("day",date.toString());super.onSaveInstanceState(b);}
    private void load(){
        long ticket=++generation;LocalDate requested=date;ZoneId zone=ZoneId.systemDefault();
        heading.setText("Журнал · "+requested);rows.removeAllViews();status.setText("Чтение записей…");
        executor.execute(()->{
            try{
                var snapshot=TypedJournalClient.read(this,Period.days(requested,requested.plusDays(1),zone));
                var view=JournalDisplay.render(snapshot,zone);
                runOnUiThread(()->{
                    if(!visible||ticket!=generation||isFinishing())return;
                    status.setText(view.header());
                    if(view.rows().isEmpty())add("Нет записей за выбранный день. Это не означает отсутствие событий.",false);
                    for(var row:view.rows())add(row.text(),row.voided());
                });
            }catch(Exception e){runOnUiThread(()->{
                if(!visible||ticket!=generation||isFinishing())return;
                rows.removeAllViews();status.setText("Журнал недоступен. Проверьте CORE и разрешения, затем обновите.");
            });}
        });
    }
    private void add(String text,boolean voided){
        TextView item=new TextView(this);item.setText(text);item.setTextSize(16);item.setPadding(0,14,0,14);
        if(voided){
            // Strike only the historical value, never the warning label.
            int split=text.indexOf('\n');
            if(split>0){
                var styled=new android.text.SpannableString(text);
                styled.setSpan(new android.text.style.StrikethroughSpan(),0,split,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                item.setText(styled);
            }
        }
        rows.addView(item);
    }
}
