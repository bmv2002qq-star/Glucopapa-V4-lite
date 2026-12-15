package org.glukopapa.v4.lite.working;
import android.app.Activity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.Executors;

/** Today's recorded facts, not meal plans, forecasts or nutrition goals. */
final class CoreHomeNutrition extends LinearLayout {
    private final Activity activity;
    private final WorkingOwnerState owner;
    private final TextView data;
    private final LinearLayout recent;
    private final android.widget.Button actions;
    private boolean expanded;
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private long generation;
    private ZoneId shownZone;
    private LocalDate shownDay;
    private boolean clockWatching;
    private final android.content.BroadcastReceiver clock=new android.content.BroadcastReceiver(){
        @Override public void onReceive(android.content.Context context,android.content.Intent intent){
            if(!clockWatching)return;
            ZoneId zone=ZoneId.systemDefault();
            if(android.content.Intent.ACTION_TIME_CHANGED.equals(intent.getAction())
                    || !zone.equals(shownZone) || !LocalDate.now(zone).equals(shownDay))refresh();
        }
    };
    void start(){
        if(clockWatching)return;
        var filter=new android.content.IntentFilter(android.content.Intent.ACTION_TIME_TICK);
        filter.addAction(android.content.Intent.ACTION_TIME_CHANGED);
        filter.addAction(android.content.Intent.ACTION_DATE_CHANGED);
        filter.addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED);
        activity.registerReceiver(clock,filter,android.content.Context.RECEIVER_NOT_EXPORTED);
        clockWatching=true;
    }
    CoreHomeNutrition(Activity activity,WorkingOwnerState owner){
        super(activity);this.activity=activity;this.owner=owner;setOrientation(VERTICAL);
        var title=new TextView(activity);title.setText("Питание сегодня");title.setAccessibilityHeading(true);addView(title);
        data=new TextView(activity);addView(data);
        actions=new android.widget.Button(activity);actions.setText("Последние действия");addView(actions);
        recent=new LinearLayout(activity);recent.setOrientation(VERTICAL);recent.setVisibility(GONE);addView(recent);
        actions.setOnClickListener(v->{expanded=!expanded;refresh();});
    }
    void refresh(){
        long ticket=++generation;
        if(!owner.ready()||!WorkLedgerMode.canStart(activity)){setVisibility(GONE);data.setText("");recent.removeAllViews();return;}
        setVisibility(VISIBLE);data.setText("Читаю подтверждённые записи…");
        boolean includeRecent=expanded;
        recent.removeAllViews();recent.setVisibility(includeRecent?VISIBLE:GONE);
        actions.setText(includeRecent?"Скрыть последние действия":"Последние действия");
        ZoneId zone=ZoneId.systemDefault();LocalDate day=LocalDate.now(zone);
        shownZone=zone;shownDay=day;
        io.execute(()->{
            WorkingJournalReader.Nutrition totals=null;
            java.util.List<WorkingJournalReader.Fact> newest=null;
            CoreFactLedger.Head exactHead=null;long exactSeq=-1;
            try(var ledger=new CoreFactLedger(activity)){
                var head=ledger.head(WorkingOwnerState.PROFILE);
                if(head!=null){
                    var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,head.epoch());
                    var reader=WorkLedgerMode.reader(ledger,()->owner.ready()?WorkingOwnerState.PROFILE:null);
                    long seq=reader.snapshotSequence(scope,head);
                    var range=new WorkingJournalReader.Query(day.atStartOfDay(zone).toInstant(),
                        day.plusDays(1).atStartOfDay(zone).toInstant(),1);
                    var result=reader.nutrition(scope,head,seq,range);
                    var rows=includeRecent?reader.newest(scope,head,seq,java.time.Instant.now()):null;
                    if(head.equals(ledger.head(WorkingOwnerState.PROFILE))&&seq==reader.snapshotSequence(scope,head)){
                        totals=result;newest=rows;exactHead=head;exactSeq=seq;
                    }
                }
            }catch(RuntimeException ignored){}
            var result=totals;
            var actionsRead=newest;var linkHead=exactHead;long linkSeq=exactSeq;
            activity.runOnUiThread(()->{
                if(ticket!=generation||activity.isFinishing()||activity.isDestroyed()||!owner.ready())return;
                if(!zone.equals(ZoneId.systemDefault())||!day.equals(LocalDate.now(zone))){refresh();return;}
                if(result==null||result.tooMany())data.setText("Итоги подтверждённых записей недоступны.");
                else if(result.meals()==0)data.setText("За сегодня нет подтверждённых записей еды.");
                else data.setText("Подтверждённых записей еды: "+result.meals()+"\nУглеводы: "+format(result.carbs()," г")+
                    " · Белки: "+format(result.protein()," г")+" · Жиры: "+format(result.fat()," г")+
                    " · Энергия: "+format(result.energy()," ккал"));
                if(includeRecent)renderActions(actionsRead,zone,linkHead,linkSeq,ticket);
            });
        });
    }
    private void renderActions(java.util.List<WorkingJournalReader.Fact> rows,ZoneId zone,
                               CoreFactLedger.Head head,long seq,long ticket){
        if(rows==null || rows.isEmpty()){
            var empty=new TextView(activity);
            empty.setText(rows==null?"Последние действия недоступны.":"Нет подтверждённых действий.");
            recent.addView(empty);return;
        }
        var format=java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm");
        for(var row:rows){
            String type=row.payload() instanceof WorkingFactPayload.MealFact?"Еда":
                row.payload() instanceof WorkingFactPayload.InjectionFact?"Инъекция":"Запись";
            var button=new android.widget.Button(activity);
            button.setText(format.format(row.occurred().atZone(zone))+" · "+type+WorkJournalDetailsActivity.rowCaption(row.payload()));
            button.setFilterTouchesWhenObscured(true);
            button.setOnClickListener(v->{
                if(ticket==generation && expanded && owner.ready() && WorkLedgerMode.canStart(activity))
                    WorkJournalDetailsActivity.openRecent(activity,row.id(),head,seq);
            });
            recent.addView(button);
        }
    }
    void stop(){
        generation++;data.setText("");recent.removeAllViews();
        if(clockWatching){clockWatching=false;activity.unregisterReceiver(clock);}
        shownZone=null;shownDay=null;
    }
    void close(){stop();io.shutdownNow();}
    private static String format(BigDecimal n,String unit){return n==null?"неполные данные":n.stripTrailingZeros().toPlainString()+unit;}
}
