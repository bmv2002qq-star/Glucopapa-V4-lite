package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.content.Intent;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Local owner only: read-only details and a private handoff to the functional V2 editor. */
public final class WorkJournalDetailsActivity extends Activity {
    static final String READ_ONLY="org.glukopapa.v4.lite.core.EMBEDDED_JOURNAL";
    private final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
    private LinearLayout records;
    private TextView status;
    private Button older,newer,more,refresh,nutrition,calendar,today;
    private WorkingOwnerState owner;
    private long generation;
    private LocalDate selected;
    private int periodDays=1;
    private boolean customPeriod;
    private int calendarPeriod;
    private WorkingJournalReader.JournalKind journalKind=WorkingJournalReader.JournalKind.ALL;
    private ZoneId zone;
    private WorkingJournalReader.Continuation cursor;
    private CoreFactLedger.Head visibleHead;
    private long visibleSequence;
    private boolean reading,foreground;
    private WorkingJournalLinkGrant.Exact linked;
    private static final String RECENT="org.glukopapa.v4.lite.core.RECENT_FACT";
    private boolean recentOnly;
    static void openRecent(Activity source,String factId,CoreFactLedger.Head head,long sequence){
        if(factId==null || factId.isBlank() || head==null || sequence<0)return;
        source.startActivity(new android.content.Intent(source,WorkJournalDetailsActivity.class)
            .setAction(RECENT).putExtra("factId",factId).putExtra("epoch",head.epoch())
            .putExtra("revision",head.revision()).putExtra("sequence",sequence));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner=new WorkingOwnerState(this);
        if(!owner.ready()){finish();return;}
        zone=ZoneId.systemDefault();selected=LocalDate.now(zone);
        if(state!=null){
            if(READ_ONLY.equals(getIntent().getAction())){
                int calendar=state.getInt("journal-calendar-period",0);
                calendarPeriod=calendar==7||calendar==31?calendar:0;
                int days=state.getInt("journal-period-days",1);
                customPeriod=state.getBoolean("journal-custom-period",false) && days>=1 && days<=90;
                if(customPeriod || days==7 || days==30)periodDays=days;
                try {
                    journalKind=WorkingJournalReader.JournalKind.valueOf(state.getString("journal-fact-kind","ALL"));
                } catch(IllegalArgumentException invalid) {
                    journalKind=WorkingJournalReader.JournalKind.ALL;
                }
            }
            try{
                var saved=LocalDate.parse(state.getString("selected-journal-day",selected.toString()));
                if(!saved.isAfter(selected))selected=saved;
            }catch(java.time.DateTimeException ignored){}
        }
        if(!READ_ONLY.equals(getIntent().getAction()))getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var sc=new ScrollView(this);var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);sc.addView(root);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            root.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        if(RECENT.equals(getIntent().getAction())){
            recentOnly=true;
            if(state!=null || !WorkLedgerMode.canStart(this)){finish();return;}
            var heading=line(root,"Последнее действие");heading.setTextSize(24);
            status=line(root,"Читаю выбранную запись…");
            button(root,"На главную",this::finish);
            setContentView(sc);root.requestApplyInsets();
            return;
        }
        if(WorkingJournalLinkGrant.ACTION.equals(getIntent().getAction())){
            linked=WorkingJournalLinkGrant.parse(getIntent());
            if(state!=null || !WorkingJournalLinkGrant.stillAllowed(this,owner,linked)){finish();return;}
            var title=line(root,"Запись из журнала");title.setTextSize(24);
            status=line(root,"Читаю выбранную запись…");
            button(root,"Вернуться в Журнал",this::finish);
            setContentView(sc);root.requestApplyInsets();
            return;
        }
        var title=line(root,READ_ONLY.equals(getIntent().getAction())?"Журнал":"Подробности журнала");title.setTextSize(24);
        if(READ_ONLY.equals(getIntent().getAction())){
            button(root,"Все события",()->selectKind(WorkingJournalReader.JournalKind.ALL));
            button(root,"Только еда",()->selectKind(WorkingJournalReader.JournalKind.MEAL));
            button(root,"Только инъекции",()->selectKind(WorkingJournalReader.JournalKind.INJECTION));
        }
        if(READ_ONLY.equals(getIntent().getAction())){
            var periods=new LinearLayout(this);root.addView(periods);
            for(int days:new int[]{1,7,30}){
                var period=button(periods,days==1?"1 день":days+" дней",()->selectPeriod(days));
                period.setLayoutParams(new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
            }
            var modes=new LinearLayout(this);root.addView(modes);
            for(var mode:new int[]{7,31}){
                var choice=button(modes,mode==7?"Календарная неделя":"Календарный месяц",()->selectCalendarPeriod(mode));
                choice.setLayoutParams(new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
            }
            button(root,"Свой период",this::chooseCustomPeriod);
        }
        status=line(root,"");
        var nav=new LinearLayout(this);root.addView(nav);
        older=button(nav,"Предыдущий день",()->stepDay(-1));
        newer=button(nav,"Следующий день",()->stepDay(1));
        for(var b:new Button[]{older,newer})b.setLayoutParams(new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
        var dates=new LinearLayout(this);root.addView(dates);
        calendar=button(dates,"Выбрать дату",this::chooseDay);
        today=button(dates,"Сегодня",()->selectDay(LocalDate.now(ZoneId.systemDefault())));
        for(var b:new Button[]{calendar,today})b.setLayoutParams(new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
        if(READ_ONLY.equals(getIntent().getAction())){
            line(root,"Журнал не загружает показания CGM.");
            button(root,"Открыть состояние CGM",()->{
                if(foreground && owner.ready() && WorkLedgerMode.canStart(this))
                    startActivity(new android.content.Intent(this,WorkSourceStatusActivity.class));
            });
        }
        refresh=button(root,"Обновить день",this::reset);
        boolean embedded=READ_ONLY.equals(getIntent().getAction());
        nutrition=button(root,embedded?"Итоги еды за выбранный период":"Итоги питания",()->{
            if(embedded)calculateNutrition(periodDays);else chooseNutrition();
        });
        records=new LinearLayout(this);records.setOrientation(LinearLayout.VERTICAL);root.addView(records);
        more=button(root,"Следующая страница",()->fetch(false));
        setContentView(sc);root.requestApplyInsets();
    }

    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(recentOnly)openRecentFact();
        else if(linked!=null)openJournalLink();
        else if(records!=null)reset();
    }
    private void openRecentFact(){
        var args=getIntent();
        String id=args.getStringExtra("factId");
        var head=new CoreFactLedger.Head(args.getLongExtra("epoch",-1),args.getLongExtra("revision",-1));
        long sequence=args.getLongExtra("sequence",-1),token=++generation;
        if(id==null || id.isBlank() || head.epoch()<0 || head.revision()<1 || sequence<0
                || !owner.ready() || !WorkLedgerMode.canStart(this)){finish();return;}
        var expectedZone=zone;
        io.execute(()->{
            WorkingJournalReader.Fact found=null;
            java.util.Map<String,java.math.BigDecimal> original=null;
            try(var ledger=new CoreFactLedger(this)){
                var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,head.epoch());
                var reader=journalReader(ledger);
                var fact=reader.exactFact(scope,head,sequence,id);
                if(fact!=null){
                    var before=fact.amended() && fact.payload() instanceof WorkingFactPayload.MealFact
                        ?reader.originalMealPortions(scope,head,sequence,fact)
                        :java.util.Map.<String,java.math.BigDecimal>of();
                    if(before!=null && reader.snapshotSequence(scope,head)==sequence){found=fact;original=before;}
                }
            }catch(RuntimeException unavailable){}
            var fact=found;var before=original;
            runOnUiThread(()->{
                if(token!=generation || !foreground || isFinishing() || isDestroyed())return;
                if(!owner.ready() || !WorkLedgerMode.canStart(this)){finish();return;}
                if(fact==null || !expectedZone.equals(ZoneId.systemDefault()) || !linkedSnapshotCurrent(head,sequence)){
                    status.setText("Запись недоступна. Вернитесь на главную.");return;
                }
                status.setText("Открыта только выбранная запись.");
                detailDialog(fact,before,head,sequence,false);
            });
        });
    }
    private void openJournalLink(){
        var request=linked;
        if(!WorkingJournalLinkGrant.stillAllowed(this,owner,request)){finish();return;}
        long token=++generation;
        io.execute(()->{
            WorkingJournalReader.Fact found=null;
            CoreFactLedger.Head head=null;
            long sequence=-1;
            boolean eligible=false;
            java.util.Map<String,java.math.BigDecimal> original=null;
            try(var ledger=new CoreFactLedger(this)){
                if(WorkingJournalLinkGrant.stillAllowed(this,owner,request)){
                    head=ledger.head(WorkingOwnerState.PROFILE);
                    if(head!=null){
                        var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,head.epoch());
                        var reader=journalReader(ledger);
                        sequence=reader.snapshotSequence(scope,head);
                        var exact=reader.exactFact(scope,head,sequence,request.id());
                        if(exact!=null){
                            var before=exact.amended() && exact.payload() instanceof WorkingFactPayload.MealFact
                                ?reader.originalMealPortions(scope,head,sequence,exact)
                                :java.util.Map.<String,java.math.BigDecimal>of();
                            if(before!=null && reader.snapshotSequence(scope,head)==sequence){
                                found=exact;original=before;
                                eligible=!exact.amended() && WorkLedgerMode.canCorrect(this,ledger,exact.id(),head,sequence);
                            }
                        }
                    }
                }
            }catch(RuntimeException unavailable){}
            var fact=found;var checked=head;var readSequence=sequence;var before=original;var editable=eligible;
            runOnUiThread(()->{
                if(token!=generation || !foreground || linked!=request || isFinishing() || isDestroyed())return;
                if(!WorkingJournalLinkGrant.stillAllowed(this,owner,request)){finish();return;}
                if(fact==null){status.setText("Запись недоступна. Обновите Журнал.");return;}
                status.setText("Открыта только выбранная запись.");
                detailDialog(fact,before,checked,readSequence,editable);
            });
        });
    }
    @Override protected void onStop(){
        generation++;cursor=null;visibleHead=null;reading=false;
        if(records!=null){records.removeAllViews();status.setText("");}
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        if(selected!=null)out.putString("selected-journal-day",selected.toString());
        out.putInt("journal-period-days",periodDays);
        out.putBoolean("journal-custom-period",customPeriod);
        out.putInt("journal-calendar-period",calendarPeriod);
        if(READ_ONLY.equals(getIntent().getAction()))out.putString("journal-fact-kind",journalKind.name());
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private boolean refreshZone() {
        var current=ZoneId.systemDefault();
        if(zone.equals(current))return false;
        var now=Instant.now();var today=now.atZone(current).toLocalDate();
        if(selected.equals(now.atZone(zone).toLocalDate()) || selected.isAfter(today))selected=today;
        zone=current;return true;
    }
    private void stepDay(int offset) {
        if(!foreground || reading || !owner.ready())return;
        boolean changed=refreshZone();
        boolean embedded=READ_ONLY.equals(getIntent().getAction());
        var latest=LocalDate.now(zone);
        if(embedded && calendarPeriod!=0){
            var anchor=calendarPeriod==7?selected.plusWeeks(offset):selected.plusMonths(offset);
            var firstPeriodDay=periodStart(anchor,periodDays);
            if(!firstPeriodDay.isAfter(latest)){selected=anchor.isAfter(latest)?latest:anchor;reset();}
            else if(changed)reset();
            return;
        }
        var day=selected.plusDays(embedded?(long)offset*periodDays:offset);
        if(embedded && offset>0 && selected.isBefore(latest) && day.isAfter(latest))day=latest;
        if(!day.isAfter(LocalDate.now(zone))){selected=day;reset();}
        else if(changed)reset();
    }
    private void selectDay(LocalDate day){
        if(!foreground || reading || !owner.ready())return;
        boolean changed=refreshZone();
        if(!day.isAfter(LocalDate.now(zone)) && !day.equals(selected)){selected=day;reset();}
        else if(changed)reset();
    }
    private void chooseDay(){
        if(!foreground || reading || !owner.ready() || (active!=null&&active.isShowing()))return;
        if(refreshZone())reset();
        var now=LocalDate.now(zone);
        var dialog=new DatePickerDialog(this,(view,y,m,d)->selectDay(LocalDate.of(y,m+1,d)),
            selected.getYear(),selected.getMonthValue()-1,selected.getDayOfMonth());
        dialog.setTitle("Выбор дня журнала");
        dialog.setButton(DatePickerDialog.BUTTON_NEGATIVE,"Отмена",(d,w)->d.cancel());
        dialog.getDatePicker().setMaxDate(now.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()-1);
        active=dialog;
        if(!READ_ONLY.equals(getIntent().getAction()) && dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void reset(){
        refreshZone();++generation;cursor=null;visibleHead=null;reading=false;fetch(true);
    }
    private void controls(){
        if(READ_ONLY.equals(getIntent().getAction())){
            older.setText(calendarPeriod==7?"Предыдущая неделя":calendarPeriod==31?"Предыдущий месяц":customPeriod?"Предыдущий период":periodDays==1?"Предыдущий день":"Назад на "+periodDays+" дней");
            newer.setText(calendarPeriod==7?"Следующая неделя":calendarPeriod==31?"Следующий месяц":customPeriod?"Следующий период":periodDays==1?"Следующий день":"Вперёд на "+periodDays+" дней");
            refresh.setText(calendarPeriod==0&&periodDays==1&&!customPeriod?"Обновить день":"Обновить период");
        }
        older.setEnabled(!reading);newer.setEnabled(!reading&&periodEnd(selected).isBefore(LocalDate.now(zone)));
        refresh.setEnabled(!reading);more.setEnabled(!reading&&cursor!=null);
        nutrition.setEnabled(!reading&&visibleHead!=null);
        calendar.setEnabled(!reading);today.setEnabled(!reading&&!selected.equals(LocalDate.now(zone)));
    }

    private void chooseCustomPeriod(){
        if(!foreground || reading || !owner.ready() || active!=null&&active.isShowing())return;
        if(refreshZone()){reset();return;}
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int inset=Math.round(20*getResources().getDisplayMetrics().density);
        body.setPadding(inset,0,inset,0);
        line(body,"Обе даты включительно. Формат: ГГГГ-ММ-ДД.");
        var from=new android.widget.EditText(this);var to=new android.widget.EditText(this);
        from.setContentDescription("Дата начала периода");to.setContentDescription("Дата конца периода");
        from.setSingleLine(true);to.setSingleLine(true);
        from.setText(periodStart(selected,periodDays).toString());to.setText(periodEnd(selected).toString());
        line(body,"Начало");body.addView(from);line(body,"Конец");body.addView(to);
        var validation=line(body,"");
        validation.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        var alert=new android.app.AlertDialog.Builder(this).setTitle("Свой период журнала")
            .setView(body).setNegativeButton("Отмена",null).setPositiveButton("Применить",null).create();
        active=alert;alert.show();
        alert.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            LocalDate first,last;
            try{
                first=LocalDate.parse(from.getText().toString().trim());
                last=LocalDate.parse(to.getText().toString().trim());
            }catch(java.time.DateTimeException invalid){
                validation.setText("Проверьте обе даты: ГГГГ-ММ-ДД.");return;
            }
            long days=java.time.temporal.ChronoUnit.DAYS.between(first,last)+1L;
            if(days<1||days>90||last.isAfter(LocalDate.now(ZoneId.systemDefault()))||first.getYear()<1900){
                validation.setText("Укажите период от 1 до 90 дней, не позже сегодня.");return;
            }
            if(!foreground||!owner.ready()||isFinishing()||isDestroyed())return;
            alert.dismiss();active=null;selected=last;periodDays=(int)days;calendarPeriod=0;customPeriod=true;reset();
        });
    }
    private LocalDate periodStart(LocalDate anchor,int days){
        if(calendarPeriod==7)return anchor.minusDays(anchor.getDayOfWeek().getValue()-1L);
        if(calendarPeriod==31)return anchor.withDayOfMonth(1);
        return anchor.minusDays(days-1L);
    }
    private LocalDate periodEnd(LocalDate anchor){
        if(calendarPeriod==0)return anchor;
        var full=calendarPeriod==7?periodStart(anchor,7).plusDays(6):anchor.withDayOfMonth(anchor.lengthOfMonth());
        var today=LocalDate.now(zone);
        return full.isAfter(today)?today:full;
    }
    private void selectCalendarPeriod(int mode){
        if(calendarPeriod!=mode){calendarPeriod=mode;customPeriod=false;reset();}
    }
    private void selectPeriod(int days){
        if(calendarPeriod!=0 || customPeriod || periodDays!=days){calendarPeriod=0;customPeriod=false;periodDays=days;reset();}
    }

    private void selectKind(WorkingJournalReader.JournalKind next) {
        if(journalKind==next)return;
        journalKind=next;
        reset();
    }

    private void fetch(boolean initial) {
        if(!initial && refreshZone()){reset();return;}
        if(reading || !owner.ready() || (!initial && cursor==null))return;
        reading=true;records.removeAllViews();status.setText(selected+" · Читаю журнал…");controls();
        long token=generation;var date=selected;var continuation=cursor;var timeZone=zone;var kind=journalKind;int days=calendarPeriod==0?periodDays:calendarPeriod;var prefix=calendarPeriod==7?"Календарная неделя":calendarPeriod==31?"Календарный месяц":customPeriod?"Свой период":"";var first=periodStart(date,periodDays);var endDay=periodEnd(date);
        io.execute(()->{
            WorkingJournalReader.Page page=null;CoreFactLedger.Head head=null;
            try(var ledger=new CoreFactLedger(this)){
                var profile=WorkingOwnerState.PROFILE;head=ledger.head(profile);
                if(head!=null)page=journalReader(ledger).page(
                    new WorkingJournalReader.ReadScope(profile,head.epoch()),
                    new WorkingJournalReader.Query(first.atStartOfDay(timeZone).toInstant(),
                        endDay.plusDays(1).atStartOfDay(timeZone).toInstant(),25,kind),continuation);
            }catch(RuntimeException ignored){}
            var view=page;var exact=head;
            runOnUiThread(()->{
                if(token!=generation || !foreground || !owner.ready() || isFinishing() || isDestroyed())return;
                if(!timeZone.equals(ZoneId.systemDefault())){reset();return;}
                reading=false;
                if(view==null || view.status()!=WorkingJournalReader.Status.OK || exact.revision()!=view.revision()){
                    cursor=null;visibleHead=null;status.setText(date+" · Журнал недоступен или изменился. Обновите день.");
                } else {
                    cursor=view.next();visibleHead=exact;visibleSequence=view.correctionSequence();
                    String kindLabel=switch(kind){
                        case ALL -> "Все события";
                        case MEAL -> "Только еда";
                        case INJECTION -> "Только инъекции";
                    };
                    String result=pageStatus(view.facts().isEmpty(),continuation!=null,view.next()!=null);
                    if(kind!=WorkingJournalReader.JournalKind.ALL && view.facts().isEmpty() && continuation==null && view.next()==null)
                        result=" · За этот день нет записей этого типа.";
                    if((!prefix.isEmpty() || days!=1) && view.facts().isEmpty() && continuation==null && view.next()==null)
                        result=kind==WorkingJournalReader.JournalKind.ALL?" · За этот период нет записей.":" · За этот период нет записей этого типа.";
                    String range=!prefix.isEmpty()?prefix+" · "+first+" – "+endDay:days==1?date.toString():days+" дней · "+first+" – "+endDay;
                    status.setText(range+" · "+kindLabel+result);
                    if(!view.facts().isEmpty()){
                        var headings=newJournalRow();
                        journalCell(headings,"Время",0.22f,true);
                        journalCell(headings,"CGM и тренд",0.25f,true);
                        journalCell(headings,"Подробности события",0.53f,true);
                    }
                    for(var f:view.facts()){
                        var type=f.payload() instanceof WorkingFactPayload.InjectionFact inj
                            ? (inj.injection().insulinClass()==FactCodec.InsulinClass.RAPID?"Инъекция · быстрый":"Инъекция · базальный")
                            : "Еда";
                        var local=f.occurred().atZone(timeZone);
                        var title=type+" · "+DateTimeFormatter.ofPattern(days==1?"HH:mm":"dd.MM HH:mm").format(local);
                        var caption=DateTimeFormatter.ofPattern("HH:mm:ss").format(local)+rowCaption(f.payload());
                        var row=newJournalRow();
                        var time=DateTimeFormatter.ofPattern(days==1?"HH:mm:ss":"dd.MM HH:mm:ss").format(local);
                        journalCell(row,time,0.22f,false);
                        var noReading=journalCell(row,"—",0.25f,false);
                        noReading.setContentDescription("Нет подтверждённых данных CGM для записи");
                        var select=button(row,type+rowCaption(f.payload()),()->openDetail(f,token,exact,view.correctionSequence()));
                        select.setLayoutParams(new LinearLayout.LayoutParams(0,-2,0.53f));
                        select.setMinWidth(0);
                        select.setAllCaps(false);
                        select.setTextSize(14);
                        select.setPadding(4,8,4,8);
                        select.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);
                        select.setContentDescription(title+". "+caption);
                    }
                }
                controls();
            });
        });
    }

    private LinearLayout newJournalRow(){
        var row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.TOP);
        records.addView(row,new LinearLayout.LayoutParams(-1,-2));
        return row;
    }
    private TextView journalCell(LinearLayout row,String value,float weight,boolean heading){
        var view=new TextView(this);
        view.setText(value);
        view.setTextSize(14);
        view.setLayoutParams(new LinearLayout.LayoutParams(0,-2,weight));
        int inset=Math.round(4*getResources().getDisplayMetrics().density);
        view.setPadding(inset,inset*2,inset,inset*2);
        if(heading){
            view.setTypeface(null,android.graphics.Typeface.BOLD);
            view.setAccessibilityHeading(true);
        }
        row.addView(view);
        return view;
    }
    private static String pageStatus(boolean empty,boolean continuation,boolean hasNext) {
        if(!empty)return " · Подтверждённые записи";
        if(hasNext)return " · На этой странице записей нет. Есть следующая страница.";
        return continuation?" · На этой странице записей нет. Следующей страницы нет."
            :" · За этот день нет записей.";
    }

    // Local owner context only; never include a quantity, record code, or a new data read.
    static String rowCaption(WorkingFactPayload.Payload payload) {
        if(payload instanceof WorkingFactPayload.MealFact meal) {
            var items=meal.meal().items();
            var name=captionItem(items.get(0).productId());
            int more=items.size()-1;
            return (name.isEmpty()?"":" · "+name)+(more==0?"":" · ещё позиций: "+more);
        }
        if(payload instanceof WorkingFactPayload.InjectionFact shot) {
            var name=captionItem(shot.injection().medicationId());
            return name.isEmpty()?"":" · "+name;
        }
        return "";
    }

    private static String captionItem(String raw) {
        var cleaned=new StringBuilder();
        boolean space=false;
        int count=0;
        for(int i=0;i<raw.length();) {
            int point=raw.codePointAt(i);
            i+=Character.charCount(point);
            if(Character.isWhitespace(point) || Character.isSpaceChar(point) || Character.isISOControl(point)
                || Character.getType(point)==Character.FORMAT) {
                space=cleaned.length()>0;
                continue;
            }
            int width=space?2:1;
            if(count+width>36){cleaned.append('…');break;}
            if(space)cleaned.append(' ');
            cleaned.appendCodePoint(point);
            count+=width;
            space=false;
        }
        return cleaned.toString();
    }

    private void chooseNutrition(){
        if(!foreground || reading || visibleHead==null || !owner.ready() || active!=null&&active.isShowing())return;
        if(refreshZone()){reset();return;}
        var dialog=new android.app.AlertDialog.Builder(this).setTitle("Период питания")
            .setItems(new String[]{"За выбранный день","За 7 дней","За 30 дней"},(d,k)->{
                active=null;calculateNutrition(new int[]{1,7,30}[k]);
            }).setNegativeButton("Отмена",null).create();
        active=dialog;if(!READ_ONLY.equals(getIntent().getAction()) && dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private void calculateNutrition(int days){
        if(!foreground || reading || visibleHead==null || !owner.ready())return;
        if(refreshZone()){reset();return;}
        long token=generation;
        var head=visibleHead;long sequence=visibleSequence;var endDay=periodEnd(selected);var first=periodStart(selected,days);var timeZone=zone;
        reading=true;controls();
        io.execute(()->{
            WorkingJournalReader.Nutrition result=null;
            try(var ledger=new CoreFactLedger(this)){
                var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,head.epoch());
                var query=new WorkingJournalReader.Query(first.atStartOfDay(timeZone).toInstant(),
                    endDay.plusDays(1).atStartOfDay(timeZone).toInstant(),1);
                result=journalReader(ledger).nutrition(scope,head,sequence,query);
                if(!head.equals(ledger.head(WorkingOwnerState.PROFILE)))result=null;
            }catch(RuntimeException ignored){}
            var totals=result;
            runOnUiThread(()->{
                if(token!=generation || !foreground || !owner.ready() || isFinishing() || isDestroyed())return;
                if(!timeZone.equals(ZoneId.systemDefault())){reset();return;}
                reading=false;controls();
                var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
                line(body,"Записи с "+first+" по "+endDay);
                if(READ_ONLY.equals(getIntent().getAction()))
                    line(body,"Учитывается вся записанная еда. Фильтр списка не влияет на итоги.");
                if(totals==null)line(body,"Итоги недоступны. Обновите журнал и повторите.");
                else if(totals.tooMany())line(body,"Записей слишком много. Выберите более короткий период.");
                else if(totals.meals()==0)line(body,"Нет записанной еды за этот период.");
                else {
                    line(body,"Записей еды: "+totals.meals());
                    line(body,"Углеводы: "+periodNutrient(totals.carbs(),"г",totals.missing().carbs(),totals.meals()));
                    line(body,"Белки: "+periodNutrient(totals.protein(),"г",totals.missing().protein(),totals.meals()));
                    line(body,"Жиры: "+periodNutrient(totals.fat(),"г",totals.missing().fat(),totals.meals()));
                    line(body,"Энергия: "+periodNutrient(totals.energy(),"ккал",totals.missing().energy(),totals.meals()));
                    line(body,"Только сохранённые записи. Это не подтверждение полноты питания.");
                }
                var scroll=new ScrollView(this);scroll.addView(body);
                var dialog=new android.app.AlertDialog.Builder(this).setTitle(READ_ONLY.equals(getIntent().getAction())?"Итоги записанной еды":"Итоги записанного питания")
                    .setView(scroll).setPositiveButton("Закрыть",null).create();
                active=dialog;if(!READ_ONLY.equals(getIntent().getAction()) && dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                dialog.show();
            });
        });
    }

    private static String periodNutrient(java.math.BigDecimal n,String unit,int missing,int total) {
        return n==null ? "неполные данные (нет значения: "+missing+" из "+total+")"
            : n.stripTrailingZeros().toPlainString()+" "+unit;
    }

    private WorkingJournalReader journalReader(CoreFactLedger ledger){
        return WorkLedgerMode.reader(ledger,()->owner.ready()?WorkingOwnerState.PROFILE:null);
    }

    private void openDetail(WorkingJournalReader.Fact fact,long pageToken,CoreFactLedger.Head head,long sequence) {
        if(!owner.ready() || reading || pageToken!=generation || !Objects.equals(head,visibleHead) || sequence!=visibleSequence)return;
        if(refreshZone()){reset();return;}
        reading=true;controls();
        io.execute(()->{
            java.util.Map<String,java.math.BigDecimal> original=null;
            WorkingJournalReader.Fact checked=null;
            boolean canCorrect=false;
            try(var ledger=new CoreFactLedger(this)){
                var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,head.epoch());
                var reader=journalReader(ledger);
                var fresh=reader.exactFact(scope,head,sequence,fact.id());
                if(fresh!=null){
                    var before=fresh.amended() && fresh.payload() instanceof WorkingFactPayload.MealFact
                        ?reader.originalMealPortions(scope,head,sequence,fresh)
                        :java.util.Map.<String,java.math.BigDecimal>of();
                    if(before!=null && reader.snapshotSequence(scope,head)==sequence){
                        checked=fresh;
                        original=before;
                        if(!fresh.amended())canCorrect=WorkLedgerMode.canCorrect(this,ledger,fresh.id(),head,sequence);
                    }
                }
            }
            catch(RuntimeException ignored){}
            var current=checked;
            var verified=original;
            boolean correction=canCorrect;
            runOnUiThread(()->{
                if(pageToken!=generation || !foreground || isFinishing() || isDestroyed() || !owner.ready())return;
                if(refreshZone()){reset();return;}
                reading=false;controls();
                if(current==null || verified==null){cursor=null;visibleHead=null;records.removeAllViews();controls();
                    status.setText(selected+" · Журнал изменился. Обновите день.");return;}
                detailDialog(current,verified,head,sequence,correction);
            });
        });
    }

    private android.app.AlertDialog active;
    @Override protected void onPause(){
        foreground=false;
        if(active!=null){active.dismiss();active=null;}
        if((recentOnly || linked!=null) && !isFinishing())finish();
        super.onPause();
    }
    private void detailDialog(WorkingJournalReader.Fact fact,java.util.Map<String,java.math.BigDecimal> original,
                              CoreFactLedger.Head head,long sequence,boolean canCorrect) {
        detailDialog(fact,original,head,sequence,canCorrect,null);
    }
    private void detailDialog(WorkingJournalReader.Fact fact,java.util.Map<String,java.math.BigDecimal> original,
                              CoreFactLedger.Head head,long sequence,boolean correctionAllowed,Runnable returnToInjection) {
        boolean canCorrect=correctionAllowed && !READ_ONLY.equals(getIntent().getAction());
        boolean routeMeal=correctionAllowed && READ_ONLY.equals(getIntent().getAction())
            && !recentOnly && linked==null && returnToInjection==null
            && fact.payload() instanceof WorkingFactPayload.MealFact meal
            && WorkingCorrectionPreview.editableManualMeal(meal.meal());
        if(active!=null && active.isShowing())return;
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        if(!canCorrect && !routeMeal && !fact.amended() && !recentOnly && linked==null && returnToInjection==null
            && READ_ONLY.equals(getIntent().getAction()))
            line(body,"Эту запись здесь нельзя исправить. Исходная запись сохранена.");
        if(fact.amended())line(body,"Запись исправлена. Показаны значения с учётом поправки.");
        line(body,(fact.amended()?"Исходная запись подтверждена: ":"Подтверждено: ")+
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(fact.confirmed().atZone(zone)));
        if(fact.payload() instanceof WorkingFactPayload.MealFact f) {
            line(body,"Код записи еды: "+fact.id()).setTextIsSelectable(true);
            if(WorkLedgerMode.functional() && !READ_ONLY.equals(getIntent().getAction())
                && linked==null && !recentOnly && returnToInjection==null && head!=null)
                button(body,"Связать с уже сделанной инъекцией",()->{
                    if(!foreground || !owner.ready() || !Objects.equals(head,visibleHead) || sequence!=visibleSequence)return;
                    startActivity(new Intent(this,CoreLocalInjectionActivity.class).setAction("local-linked-injection")
                        .putExtra("meal-id",fact.id()).putExtra("meal-epoch",head.epoch())
                        .putExtra("meal-revision",head.revision()).putExtra("meal-sequence",sequence));
                });
            long linkedPlan=PlanFactContext.linkedRevision(f.meal().planId());
            if(linkedPlan>0)line(body,"Контекст черновика: ревизия "+linkedPlan+". Записана фактическая порция.");
            if(!recentOnly && returnToInjection==null && (linked==null || linked.id().equals(fact.id()))){
                var related=new LinearLayout(this);related.setOrientation(LinearLayout.VERTICAL);
                button(body,"Связанные инъекции за день записи",
                    ()->showLinkedInjections(fact,head,sequence,related)).setFilterTouchesWhenObscured(true);
                body.addView(related);
            }
            line(body,"Итого по записанному составу");
            try{
                var total=f.meal().totals();
                line(body,"Всего углеводов: "+nutrient(total.carbsG(),"г"));
                line(body,"Всего белков: "+nutrient(total.proteinG(),"г"));
                line(body,"Всего жиров: "+nutrient(total.fatG(),"г"));
                line(body,"Всего энергии: "+nutrient(total.kcal(),"ккал"));
            }catch(IllegalArgumentException outsideDisplayContract){
                line(body,"Итоги состава недоступны. Записанные строки сохранены.");
            }
            for(var item:f.meal().items()){
                line(body,"Продукт: "+safe(item.productId()));
                var portionUnit=item.unit()==FactCodec.Unit.G?"г":"мл";
                line(body,"Записанная порция: "+item.portion().toPlainString()+" "+portionUnit);
                var before=original.get(item.rowId());
                if(before!=null)line(body,"Исходная порция: "+before.toPlainString()+" "+portionUnit);
                line(body,"Источник записи: "+safe(item.source())+" · версия "+safe(item.version()));
                line(body,"Углеводы: "+nutrient(item.nutrients().carbsG(),"г"));
                line(body,"Белки: "+nutrient(item.nutrients().proteinG(),"г"));
                line(body,"Жиры: "+nutrient(item.nutrients().fatG(),"г"));
                line(body,"Энергия: "+nutrient(item.nutrients().kcal(),"ккал"));
            }
        } else if(fact.payload() instanceof WorkingFactPayload.InjectionFact f) {
            var i=f.injection();
            line(body,"Название: "+safe(i.medicationId()));
            line(body,WorkingFactReviewDialog.injectionClass(i.insulinClass()));
            line(body,"Записано: "+i.recordedUnits().toPlainString()+" ЕД");
            line(body,i.mealFactId()==null?"Связь с едой не указана.":"Связь с записью еды сохранена.");
            if(i.mealFactId()!=null){
                line(body,"Код связанной еды: "+i.mealFactId()).setTextIsSelectable(true);
                if(recentOnly){ /* One selected fact only. */ }
                else if(linked==null)button(body,"Открыть связанную запись еды",()->openLinkedMeal(fact));
                else{
                    var unavailable=line(body,"");
                    var open=button(body,"Открыть связанную запись еды",
                        ()->openJournalLinkedMeal(fact,i.mealFactId(),head,sequence,canCorrect,unavailable));
                    open.setFilterTouchesWhenObscured(true);
                }
            }
        }
        var scroll=new ScrollView(this);scroll.addView(body);
        var d=new android.app.AlertDialog.Builder(this).setTitle("Подтверждённая запись").setView(scroll)
            .setPositiveButton(returnToInjection==null?"Закрыть":"Назад к инъекции",null).create();
        active=d;if(!READ_ONLY.equals(getIntent().getAction()) && d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(recentOnly || linked!=null)d.setOnDismissListener(ignored->{
            if(active==d)active=null;
            if(returnToInjection!=null && foreground && !isFinishing() && !isDestroyed())returnToInjection.run();
            else finish();
        });
        var mealActions=routeMeal?button(body,"⋯",()->{}):null;
        if(mealActions!=null){
            mealActions.setContentDescription("Действия записи еды");
            mealActions.setFilterTouchesWhenObscured(true);
        }
        if(canCorrect || routeMeal)d.setButton(android.app.AlertDialog.BUTTON_NEUTRAL,
            routeMeal?"Открыть исправление порции":linked==null?"Исправить запись":"Начать поправку в CORE",(dialog,which)->{});
        d.show();
        if(canCorrect || routeMeal){
            var edit=d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
            edit.setFilterTouchesWhenObscured(true);
            if(mealActions!=null){
                edit.setVisibility(android.view.View.GONE);
                mealActions.setOnClickListener(v->{
                    if(active!=d || !d.isShowing() || d.getWindow()==null
                        || !d.getWindow().getDecorView().hasWindowFocus()
                        || !foreground || reading || isFinishing() || isDestroyed() || !owner.ready())return;
                    var expanded=edit.getVisibility()==android.view.View.VISIBLE;
                    edit.setVisibility(expanded?android.view.View.GONE:android.view.View.VISIBLE);
                    mealActions.setContentDescription(expanded?"Действия записи еды":"Свернуть действия записи еды");
                });
            }
            edit.setOnClickListener(v->{
                if(active!=d || !d.isShowing() || d.getWindow()==null || !d.getWindow().getDecorView().hasWindowFocus()
                    || !foreground || reading || isFinishing() || isDestroyed() || !owner.ready())return;
                if(linked!=null){
                    if(!zone.equals(ZoneId.systemDefault()) || !WorkingJournalLinkGrant.stillAllowed(this,owner,linked)){
                        d.dismiss();return;
                    }
                    if(WorkLedgerMode.openLinkedCorrection(this,fact.id(),head,sequence,linked))d.dismiss();
                    return;
                }
                if(!Objects.equals(head,visibleHead) || sequence!=visibleSequence)return;
                if(refreshZone()){d.dismiss();reset();return;}
                if(WorkLedgerMode.openExactCorrection(this,fact.id(),head,sequence))d.dismiss();
            });
        }
    }

    private boolean originatingLinkCurrent(WorkingJournalLinkGrant.Exact request,long token,ZoneId expectedZone) {
        return foreground && linked==request && generation==token && !isFinishing() && !isDestroyed()
            && zone.equals(expectedZone) && expectedZone.equals(ZoneId.systemDefault())
            && WorkingJournalLinkGrant.stillAllowed(this,owner,request);
    }

    /** Read-only related record; never creates a new signed exact-card or editor grant. */
    private void openJournalLinkedMeal(WorkingJournalReader.Fact injection,String mealId,CoreFactLedger.Head expected,
                                       long sequence,boolean canCorrect,TextView unavailable) {
        var request=linked;var from=active;var expectedZone=zone;long token=generation;
        if(reading || from==null || !from.isShowing() || from.getWindow()==null
            || !from.getWindow().getDecorView().hasWindowFocus() || request==null || expected==null
            || sequence<0 || !request.id().equals(injection.id()))return;
        if(!originatingLinkCurrent(request,token,expectedZone)){from.dismiss();return;}
        reading=true;unavailable.setText("");
        io.execute(()->{
            WorkingJournalReader.Fact found=null;
            java.util.Map<String,java.math.BigDecimal> original=null;
            try(var ledger=new CoreFactLedger(this)){
                if(expectedZone.equals(ZoneId.systemDefault()) && WorkingJournalLinkGrant.stillAllowed(this,owner,request)){
                    var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,expected.epoch());
                    var reader=journalReader(ledger);
                    var candidate=reader.linkedMeal(scope,expected,sequence,injection.id());
                    if(candidate!=null && mealId.equals(candidate.id())){
                        var before=candidate.amended()?reader.originalMealPortions(scope,expected,sequence,candidate)
                            :java.util.Map.<String,java.math.BigDecimal>of();
                        if(before!=null && reader.snapshotSequence(scope,expected)==sequence){
                            found=candidate;original=before;
                        }
                    }
                }
            }catch(RuntimeException ignored){}
            var target=found;var before=original;
            runOnUiThread(()->{
                reading=false;
                if(active!=from || !from.isShowing())return;
                if(!originatingLinkCurrent(request,token,expectedZone)){from.dismiss();return;}
                // Check the pinned snapshot again at publication; never refresh into a more recent grant or epoch.
                if(target==null || !linkedSnapshotCurrent(expected,sequence)){
                    unavailable.setText("Связанная запись недоступна или журнал изменился.");return;
                }
                if(!originatingLinkCurrent(request,token,expectedZone)){from.dismiss();return;}
                from.setOnDismissListener(null);from.dismiss();active=null;
                status.setText("Открыта точная связь выбранной инъекции.");
                detailDialog(target,before,expected,sequence,false,()->{
                    if(!originatingLinkCurrent(request,token,expectedZone) || !linkedSnapshotCurrent(expected,sequence)
                        || !originatingLinkCurrent(request,token,expectedZone)){finish();return;}
                    status.setText("Открыта только выбранная запись.");
                    detailDialog(injection,java.util.Map.of(),expected,sequence,canCorrect);
                });
            });
        });
    }

    private void showLinkedInjections(WorkingJournalReader.Fact meal,CoreFactLedger.Head head,long sequence,LinearLayout target){
        var from=active;var request=linked;var expectedZone=zone;long ticket=generation;
        if(reading || from==null || !from.isShowing() || head==null || sequence<0
            || !mealLinkViewCurrent(request,ticket,expectedZone))return;
        reading=true;target.removeAllViews();
        io.execute(()->{
            WorkingJournalReader.LinkedDay found=null;
            try(var ledger=new CoreFactLedger(this)){
                var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,head.epoch());
                found=journalReader(ledger).linkedInjectionsOnMealDay(scope,head,sequence,meal.id(),expectedZone);
            }catch(RuntimeException unavailable){}
            var result=found;
            runOnUiThread(()->{
                if(ticket==generation){reading=false;if(request==null)controls();}
                if(active!=from || !from.isShowing())return;
                if(!mealLinkViewCurrent(request,ticket,expectedZone)){from.dismiss();return;}
                if(!linkedSnapshotCurrent(head,sequence) || result==null
                    || result.status()==WorkingJournalReader.LinkedDayStatus.UNAVAILABLE){
                    line(target,"Связанные инъекции недоступны. Обновите журнал.");return;
                }
                if(!mealLinkViewCurrent(request,ticket,expectedZone)){from.dismiss();return;}
                if(result.status()==WorkingJournalReader.LinkedDayStatus.TOO_MANY){
                    line(target,"В день записи больше 100 записей. Список связей не показан.");return;
                }
                if(result.injections().isEmpty()){
                    line(target,"За день записи явно связанных инъекций нет.");return;
                }
                line(target,"Явно связанные инъекции за день записи: "+result.injections().size());
                for(var shot:result.injections()){
                    var item=((WorkingFactPayload.InjectionFact)shot.payload()).injection();
                    line(target,DateTimeFormatter.ofPattern("HH:mm").format(shot.occurred().atZone(expectedZone))
                        +" · "+safe(item.medicationId()));
                }
            });
        });
    }

    private boolean mealLinkViewCurrent(WorkingJournalLinkGrant.Exact request,long ticket,ZoneId expectedZone){
        return request!=null?originatingLinkCurrent(request,ticket,expectedZone)
            :foreground && linked==null && ticket==generation && !isFinishing() && !isDestroyed()
                && zone.equals(expectedZone) && expectedZone.equals(ZoneId.systemDefault()) && owner.ready();
    }

    private boolean linkedSnapshotCurrent(CoreFactLedger.Head expected,long sequence) {
        try(var ledger=new CoreFactLedger(this)){
            var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,expected.epoch());
            return journalReader(ledger).snapshotSequence(scope,expected)==sequence;
        }catch(RuntimeException denied){return false;}
    }

    private void openLinkedMeal(WorkingJournalReader.Fact injection){
        if(reading || visibleHead==null || !owner.ready())return;
        if(active!=null){active.dismiss();active=null;}
        if(refreshZone()){reset();return;}
        long ticket=generation;var expected=visibleHead;long sequence=visibleSequence;
        reading=true;controls();
        io.execute(()->{
            WorkingJournalReader.Fact found=null;
            java.util.Map<String,java.math.BigDecimal> original=null;
            boolean canCorrect=false;
            try(var ledger=new CoreFactLedger(this)){
                var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,expected.epoch());
                var reader=journalReader(ledger);
                var candidate=reader.linkedMeal(scope,expected,sequence,injection.id());
                if(candidate!=null){
                    var before=candidate.amended()?reader.originalMealPortions(scope,expected,sequence,candidate):java.util.Map.<String,java.math.BigDecimal>of();
                    if(before!=null && expected.equals(ledger.head(WorkingOwnerState.PROFILE)) && reader.snapshotSequence(scope,expected)==sequence){
                        found=candidate;
                        original=before;
                        if(!candidate.amended())
                            canCorrect=WorkLedgerMode.canCorrect(this,ledger,candidate.id(),expected,sequence);
                    }
                }
            }catch(RuntimeException ignored){}
            var target=found;
            var verifiedOriginal=original;
            boolean correction=canCorrect;
            runOnUiThread(()->{
                if(!foreground || ticket!=generation || !owner.ready() || isFinishing() || isDestroyed())return;
                if(refreshZone()){reset();return;}
                reading=false;
                if(target==null){
                    cursor=null;visibleHead=null;records.removeAllViews();controls();
                    status.setText("Связанная запись недоступна или журнал изменился. Обновите день.");return;
                }
                controls();detailDialog(target,verifiedOriginal,expected,sequence,correction && !READ_ONLY.equals(getIntent().getAction()));
            });
        });
    }

    private static String safe(String value) {
        var b=new StringBuilder();
        value.codePoints().forEach(p->{if(Character.isISOControl(p)||Character.getType(p)==Character.FORMAT)b.append(' ');else b.appendCodePoint(p);});
        return b.toString();
    }
    private static String nutrient(java.math.BigDecimal n,String unit){return n==null?"не указано":n.toPlainString()+" "+unit;}
    private TextView line(LinearLayout box,String value){var v=new TextView(this);v.setText(value);box.addView(v);return v;}
    private Button button(LinearLayout box,String label,Runnable r){var v=new Button(this);v.setText(label);v.setOnClickListener(x->r.run());box.addView(v);return v;}
}
