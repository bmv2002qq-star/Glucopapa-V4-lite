package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.widget.*;
import android.view.ViewGroup;
import java.time.*;
import java.util.concurrent.*;
import org.glukopapa.v4.lite.journal.JournalReport.Period;

/** Debug-only synthetic history and explicitly confirmed historical void. No treatment controls. */
public final class JournalActivity extends Activity {
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private LocalDate date;
    private TextView heading,status,operation;
    private boolean busy,pendingOperation;
    private VoidIntent intents;
    private android.app.AlertDialog confirmation;
    private android.app.AlertDialog editor;
    android.app.AlertDialog activeEditor(){return editor;}
    android.app.AlertDialog activeConfirmation(){return confirmation;}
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
        intents=new VoidIntent(this);
        button(root,"Обновить",this::load);
        button(root,"Проверить операцию",()->exchange(true));
        button(root,"Повторить ту же операцию",()->new android.app.AlertDialog.Builder(this)
            .setMessage("Повторить отправку того же сохранённого намерения? Новая операция не создаётся.")
            .setNegativeButton("Отмена",null).setPositiveButton("Повторить",(d,w)->exchange(false)).show());
        operation=new TextView(this);root.addView(operation);
        status=new TextView(this);status.setPadding(0,16,0,16);root.addView(status);
        ScrollView scroll=new ScrollView(this);rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);scroll.addView(rows);
        root.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        setContentView(root);
    }
    private Button button(LinearLayout parent,String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setOnClickListener(v->action.run());parent.addView(b);return b;
    }
    @Override protected void onStart(){super.onStart();visible=true;exchange(true);load();}
    @Override protected void onStop(){visible=false;generation++;if(confirmation!=null)confirmation.dismiss();if(editor!=null)editor.dismiss();rows.removeAllViews();status.setText("");super.onStop();}
    @Override protected void onDestroy(){executor.shutdownNow();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle b){b.putString("day",date.toString());super.onSaveInstanceState(b);}
    private void load(){
        if(confirmation!=null)confirmation.dismiss();
        if(editor!=null)editor.dismiss();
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
                    for(int i=0;i<view.rows().size();i++){
                        var row=view.rows().get(i);
                        add(row.text(),row.voided());
                        var fact=snapshot.report().rows().get(i);
                        if(!row.voided()&&!(fact.payload() instanceof org.glukopapa.v4.lite.journal.JournalReport.Cgm)){
                            button(rows,"Исправить запись",()->edit(snapshot,fact)).setTag("edit:"+fact.id());
                            button(rows,"Аннулировать запись",()->confirm(snapshot,fact));
                        }
                    }
                });
            }catch(Exception e){runOnUiThread(()->{
                if(!visible||ticket!=generation||isFinishing())return;
                rows.removeAllViews();status.setText("Журнал недоступен. Проверьте CORE и разрешения, затем обновите.");
            });}
        });
    }
    private void edit(TypedJournalClient.Snapshot snapshot,org.glukopapa.v4.lite.journal.JournalReport.Fact fact){
        if(busy||pendingOperation||editor!=null||confirmation!=null)return;
        long ticket=generation;busy=true;
        executor.execute(()->{
            try{
                var result=CorrectionDetailClient.read(this,fact.id(),snapshot.epoch(),fact.version());
                runOnUiThread(()->{
                    busy=false;
                    if(!visible||ticket!=generation||isFinishing())return;
                    if(result.detail()==null||result.detail().state()!=org.glukopapa.v4.lite.correction.CorrectionCodec.State.CONFIRMED){
                        operation.setText("Запись недоступна для исправления: "+result.status());load();return;
                    }
                    editor=HistoricalEditor.show(this,result.detail(),draft->{
                        if(!visible||busy||pendingOperation||ticket!=generation){
                            operation.setText("Исправление не отправлено: экран или запись изменились.");
                            throw new IllegalStateException("Editor no longer active");
                        }
                        busy=true;
                        executor.execute(()->{
                            VoidIntent.Outcome outcome;
                            try{
                                TypedJournalClient.requireCurrent(this,snapshot);
                            }catch(RuntimeException e){finishStaleDraft();return;}
                            try{intents.prepareReplacement(result.detail(),draft.replacement(),draft.occurred(),Instant.now());outcome=intents.exchange(false);}
                            catch(RuntimeException e){outcome=new VoidIntent.Outcome("UNKNOWN_OUTCOME",true);}
                            finishOperation(outcome,true);
                        });
                    });
                    editor.setOnDismissListener(d->editor=null);
                });
            }catch(RuntimeException e){runOnUiThread(()->{busy=false;if(visible){operation.setText("Не удалось получить подробности записи");load();}});}
        });
    }
    private void confirm(TypedJournalClient.Snapshot snapshot,org.glukopapa.v4.lite.journal.JournalReport.Fact fact){
        if(busy||pendingOperation||editor!=null){
            operation.setText("Сначала завершите сохранённую операцию.");
            return;
        }
        if(confirmation!=null&&confirmation.isShowing())return;
        long ticket=generation;
        confirmation=new android.app.AlertDialog.Builder(this).setTitle("Аннулировать историческую запись?")
            .setMessage("Запись останется в истории и будет исключена из итогов. Это не отменяет фактически выполненный укол и не является лечебным действием.")
            .setNegativeButton("Отмена",null).setPositiveButton("Аннулировать",(d,w)->{
                if(busy||pendingOperation||!visible||ticket!=generation)return;
                busy=true;
                executor.execute(()->{
                    VoidIntent.Outcome outcome;
                    try{TypedJournalClient.requireCurrent(this,snapshot);}
                    catch(RuntimeException e){finishStaleDraft();return;}
                    try{intents.prepare(snapshot.profile(),snapshot.epoch(),fact,Instant.now());outcome=intents.exchange(false);}
                    catch(RuntimeException e){outcome=new VoidIntent.Outcome("UNKNOWN_OUTCOME",true);}
                    finishOperation(outcome);
                });
            }).create();
        confirmation.setOnDismissListener(d->confirmation=null);
        confirmation.show();
    }
    private void exchange(boolean lookup){
        if(busy)return;
        busy=true;
        executor.execute(()->{
            VoidIntent.Outcome outcome;
            boolean replacement=false;
            try{var pending=intents.pending();replacement=pending!=null&&pending.state()==org.glukopapa.v4.lite.correction.CorrectionCodec.State.CONFIRMED;
                outcome=intents.exchange(lookup);}catch(RuntimeException e){outcome=new VoidIntent.Outcome("UNKNOWN_OUTCOME",true);}
            finishOperation(outcome,replacement);
        });
    }
    private void finishStaleDraft(){
        runOnUiThread(()->{
            busy=false;
            if(!visible||isFinishing())return;
            operation.setText("Снимок изменился или недоступен. Исправление не отправлено. Проверьте обновлённый журнал.");
            load();
        });
    }
    private void finishOperation(VoidIntent.Outcome outcome){finishOperation(outcome,false);}
    private void finishOperation(VoidIntent.Outcome outcome,boolean replacement){
        runOnUiThread(()->{
            busy=false;
            pendingOperation=outcome.pending();
            if(!visible||isFinishing())return;
            operation.setText(switch(outcome.status()){
                case "NONE"->"";
                case "COMMITTED"->replacement?"Исправление подтверждено квитанцией CORE":"Аннулирование подтверждено квитанцией CORE";
                default->"Операция не подтверждена: "+outcome.status()+". Проверьте квитанцию; не создавайте новую операцию.";
            });
            if(!"NONE".equals(outcome.status()))load();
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
