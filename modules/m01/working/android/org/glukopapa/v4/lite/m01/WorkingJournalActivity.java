package org.glukopapa.v4.lite.m01;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only journal screen. Concrete host supplies locally paired CORE, never Intent input. */
public abstract class WorkingJournalActivity extends Activity {
    /** Independent fence for sensitive aggregate text, including multi-resume windows. */
    static final class NutritionFocus {
        private boolean focused;
        private boolean refreshNeeded;
        private long generation;

        void start(boolean currentlyFocused) {
            generation++;
            focused=currentlyFocused;
            refreshNeeded=!currentlyFocused;
        }

        void stop() {
            generation++;
            focused=false;
            refreshNeeded=false;
        }

        boolean change(boolean nowFocused) {
            if (focused==nowFocused) return false;
            generation++;
            focused=nowFocused;
            if (!nowFocused) {
                refreshNeeded=true;
                return false;
            }
            boolean fresh=refreshNeeded;
            refreshNeeded=false;
            return fresh;
        }

        boolean focused() { return focused; }
        long token() { return generation; }
        boolean allows(long token) { return focused && token==generation; }
    }

    private final NutritionFocus nutritionFocus=new NutritionFocus();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LocalDate day;
    private ZoneId zone;
    private LocalDate observedToday;
    private final BroadcastReceiver localDayReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            String action=intent.getAction();
            if(visible && (Intent.ACTION_DATE_CHANGED.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)
                    || Intent.ACTION_TIMEZONE_CHANGED.equals(action))
                    && refreshCalendar(Instant.now())){
                forgetReturn();load(false);
            }
        }
    };
    private static final int VISIBLE_LIMIT=120;
    private static final int RETURN_PAGE_LIMIT=4;
    // Memory only: never restore page tokens, cached views or row IDs after recreation.
    private record ReturnAnchor(Pairing pairing,LocalDate day,ZoneId zone,int period,TypeFilter filter,String factId) {}
    private ReturnAnchor returnAnchor;
    private int returnPages;
    private boolean returnSearching;
    // Bound both seen IDs and cursor pages; a valid projected page can have zero rows.
    private final JournalPageFence pages=new JournalPageFence(3000,256);
    private LinearLayout rows;
    private ScrollView scroll;
    private TextView heading,status,totals,nutrition;
    private LinearLayout nutritionPanel;
    private android.app.AlertDialog nutritionDialog, coverageDialog;
    private Button more,nextDay,today,coreHome;
    private boolean resumed;
    private long coreNavigationEpoch;
    private DatePickerDialog calendar;
    private final Button[] typeButtons=new Button[3];
    private enum TypeFilter { ALL, MEAL, INJECTION }
    private TypeFilter filter=TypeFilter.ALL;
    private boolean visible,busy;
    private static final long CHANGE_CHECK_MS=8_000;
    private String changeTag;
    private boolean checkingChange;
    private final Runnable checkChange=this::checkCurrentChange;
    private long generation;
    private String cursor;
    private Pairing displayed;
    private long count,meals,injections,matched;
    private int period=1;
    private WorkingJournalClient.Row last;
    private Instant lastMatchingTime;
    record Pairing(WorkingJournalClient.Endpoint core,String profile) {}
    abstract Pairing pairing();
    LocalDate initialDay() { return LocalDate.now(displayZone()); }
    ZoneId displayZone() { return ZoneId.systemDefault(); }
    int pageSize() { return 30; }
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm:ss");

    @Override public final void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        day=initialDay();
        zone=displayZone();observedToday=LocalDate.now(zone);
        if(state!=null) {
            try { day=LocalDate.parse(state.getString("day",day.toString())); }
            catch(java.time.DateTimeException ignored) { day=initialDay(); }
            try { observedToday=LocalDate.parse(state.getString("journal-observed-day",observedToday.toString())); }
            catch(java.time.DateTimeException ignored) { observedToday=LocalDate.now(zone); }
            try { filter=TypeFilter.valueOf(state.getString("journal-filter","ALL")); }
            catch(IllegalArgumentException ignored) { filter=TypeFilter.ALL; }
            var window=state.getInt("journal-period",1);
            if(window==7 || window==30)period=window;
        }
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
        button(nav,"Предыдущий день",()->stepDay(-1));
        button(nav,"Дата",this::chooseDay);
        nextDay=button(nav,"Следующий день",()->stepDay(1));
        for(int i=0;i<nav.getChildCount();i++)nav.getChildAt(i).setLayoutParams(
            new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        var windows=new LinearLayout(this);layout.addView(windows);
        button(windows,"День",()->selectPeriod(1)).setTag("journal-one-day");
        button(windows,"7 дней",()->selectPeriod(7)).setTag("journal-seven-days");
        button(windows,"30 дней",()->selectPeriod(30)).setTag("journal-thirty-days");
        var types=new LinearLayout(this);layout.addView(types);
        typeButtons[0]=button(types,"Все записи",()->selectFilter(TypeFilter.ALL));
        typeButtons[1]=button(types,"Только еда",()->selectFilter(TypeFilter.MEAL));
        typeButtons[2]=button(types,"Только инъекции",()->selectFilter(TypeFilter.INJECTION));
        for(var b:typeButtons)b.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        showSelectedFilter();
        var quick=new LinearLayout(this);layout.addView(quick);
        today=button(quick,"Сегодня",()->selectDay(LocalDate.now(displayZone())));
        button(quick,"Обновить",()->{forgetReturn();load(false);});
        button(quick,"О данных",this::openCoverage).setFilterTouchesWhenObscured(true);
        status=new TextView(this); status.setTag("journal-status"); layout.addView(status);
        totals=new TextView(this);totals.setTag("journal-totals");layout.addView(totals);
        totals.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        nutritionPanel=new LinearLayout(this);nutritionPanel.setGravity(android.view.Gravity.CENTER_VERTICAL);
        nutritionPanel.setVisibility(View.GONE);layout.addView(nutritionPanel);
        nutrition=new TextView(this);nutrition.setTag("journal-nutrition");
        nutritionPanel.addView(nutrition,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        var config=getResources().getConfiguration();
        if(config.screenWidthDp<380 || config.screenHeightDp<680){
            nutrition.setMaxLines(2);nutrition.setEllipsize(android.text.TextUtils.TruncateAt.END);
            var details=button(nutritionPanel,"Подробнее",this::openNutrition);
            details.setContentDescription("Подробнее об итогах питания");
            details.setFilterTouchesWhenObscured(true);
        }
        scroll=new ScrollView(this);
        rows=new LinearLayout(this); rows.setTag("journal-rows"); rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows); layout.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        coreHome=button(layout,"Открыть CORE",this::openCore);
        updateCoreHome();
        more=button(layout,"Следующая страница",()->load(true)); more.setTag("journal-more");
        setContentView(layout);
        layout.requestApplyInsets();
    }

    private Button button(LinearLayout parent,String title,Runnable action) {
        var b=new Button(this); b.setText(title); b.setOnClickListener(v->action.run()); parent.addView(b); return b;
    }

    private boolean refreshCalendar(Instant now) {
        ZoneId current=displayZone();
        LocalDate today=now.atZone(current).toLocalDate();
        if(zone.equals(current) && observedToday.equals(today))return false;
        day=JournalLocalDay.onCalendarChange(day,observedToday,today);
        zone=current;observedToday=today;
        return true;
    }
    private void stepDay(int offset) {
        if(!visible)return;
        forgetReturn();
        boolean changed=refreshCalendar(Instant.now());
        var requested=day.plusDays(offset);
        if(!requested.isAfter(LocalDate.now(zone))) { day=requested;load(false); }
        else if(changed)load(false);
    }
    private void selectDay(LocalDate date) {
        if(!visible)return;
        forgetReturn();
        boolean changed=refreshCalendar(Instant.now());
        if(date.isAfter(LocalDate.now(zone))){
            if(changed)load(false);
            return;
        }
        day=date;load(false);
    }
    private void chooseDay() {
        if(!visible || calendar!=null)return;
        if(refreshCalendar(Instant.now()))load(false);
        var dialog=new DatePickerDialog(this,(p,y,m,d)->selectDay(LocalDate.of(y,m+1,d)),
            day.getYear(),day.getMonthValue()-1,day.getDayOfMonth());
        dialog.getDatePicker().setMaxDate(LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()-1);
        dialog.setButton(DatePickerDialog.BUTTON_NEGATIVE,"Отмена",(d,w)->d.cancel());
        dialog.setOnDismissListener(d->{if(calendar==dialog)calendar=null;});
        calendar=dialog;
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void openCoverage() {
        if(!visible || !resumed || !hasWindowFocus() || isFinishing() || coverageDialog!=null)return;
        var dialog=new android.app.AlertDialog.Builder(this).setTitle("Что показывает журнал")
            .setMessage("В журнале показываются подтверждённые записи еды и инъекций. История глюкозы сюда не поступает. Пустой журнал не означает, что показаний нет.")
            .setPositiveButton("Закрыть",null).create();
        coverageDialog=dialog;
        dialog.setOnDismissListener(d->{if(coverageDialog==dialog)coverageDialog=null;});
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void selectPeriod(int days){forgetReturn();period=days;load(false);}
    private void selectFilter(TypeFilter value) {
        if(filter==value)return;
        forgetReturn();filter=value;showSelectedFilter();load(false);
    }
    private void showSelectedFilter() {
        for(int i=0;i<typeButtons.length;i++){
            boolean selected=i==filter.ordinal();
            typeButtons[i].setSelected(selected);
            typeButtons[i].setEnabled(!selected);
            typeButtons[i].setStateDescription(selected?"Выбран":null);
        }
    }
    private boolean matches(WorkingJournalClient.Row row) {
        return filter==TypeFilter.ALL ||
            (filter==TypeFilter.MEAL && row.kind()==WorkingJournalClient.Kind.MEAL) ||
            (filter==TypeFilter.INJECTION && row.kind()!=WorkingJournalClient.Kind.MEAL);
    }
    @Override protected final void onStart() {
        super.onStart();visible=true;nutritionFocus.start(hasWindowFocus());
        var dates=new IntentFilter(Intent.ACTION_DATE_CHANGED);
        dates.addAction(Intent.ACTION_TIME_CHANGED);
        dates.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(localDayReceiver,dates,Context.RECEIVER_NOT_EXPORTED);
        if(returnAnchor==null)load(false);
    }
    @Override protected final void onResume() {
        super.onResume(); resumed=true;resumeReturn();updateCoreHome();
    }
    @Override protected final void onPause() {
        resumed=false;coreNavigationEpoch++;cancelChangeCheck();updateCoreHome();
        if(nutritionDialog!=null){var dialog=nutritionDialog;nutritionDialog=null;dialog.dismiss();}
        super.onPause();
    }
    @Override public final void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!visible) return;
        boolean refresh = nutritionFocus.change(focused);
        if (!focused) {
            cancelChangeCheck();
            showNutrition(null);
        } else if (returnAnchor!=null) {
            resumeReturn();
        } else if (refresh && !isFinishing()) {
            // Recheck the grant and the snapshot on refocus even without a nutrition request.
            // Never attach a newly read aggregate to pages from the previous focused snapshot.
            load(false);
        }
        updateCoreHome();
    }
    @Override protected final void onStop() {
        visible=false;
        cancelChangeCheck();
        unregisterReceiver(localDayReceiver);
        if(returnSearching)forgetReturn();
        nutritionFocus.stop();
        if(coverageDialog!=null){var dialog=coverageDialog;coverageDialog=null;dialog.dismiss();}
        if(calendar!=null){var dialog=calendar;calendar=null;dialog.dismiss();}
        generation++; busy=false; displayed=null; clearPages(); status.setText("");
        super.onStop();
    }
    @Override protected final void onSaveInstanceState(Bundle out) { out.putString("day",day.toString());out.putString("journal-observed-day",observedToday.toString());out.putInt("journal-period",period);out.putString("journal-filter",filter.name()); super.onSaveInstanceState(out); }
    @Override protected final void onDestroy() { worker.shutdownNow(); super.onDestroy(); }

    private void load(boolean append) {
        if (!visible) return;
        Instant now=Instant.now();
        if(refreshCalendar(now))append=false; // Never use a page token for the old time window.
        if(append && (busy || cursor==null))return;
        var current=now.atZone(zone).toLocalDate();
        if(day.isAfter(current)){day=current;append=false;}
        nextDay.setEnabled(day.isBefore(current));today.setEnabled(day.isBefore(current));
        long request=++generation;
        Pairing paired=pairing();
        if(returnAnchor!=null && !sameReturnScope(paired))forgetReturn();
        if(!append || !java.util.Objects.equals(displayed,paired))clearPages();
        displayed=paired;
        more.setEnabled(false);
        var window=JournalLocalDay.window(day,period,zone);
        heading.setText(period==1?"Журнал · "+day:"Журнал · "+window.first()+" – "+day);
        if(paired==null) {
            clearPages(); busy=false;
            status.setText("Журнал не подключён к CORE.");
            return;
        }
        var start=window.start();
        var end=window.end();
        var token=cursor;
        boolean requestNutrition=token==null && filter!=TypeFilter.INJECTION && nutritionFocus.focused();
        long nutritionTicket=nutritionFocus.token();
        if (!start.isBefore(end)) { busy=false; status.setText("Этот период недоступен в выбранном часовом поясе."); return; }
        busy=true;
        updateCoreHome();
        status.setText("Чтение журнала…");
        worker.execute(()->{
            var view=requestNutrition
                ? WorkingJournalClient.firstWithNutrition(this,paired.core(),paired.profile(),start,end,pageSize())
                : new WorkingJournalClient.View(WorkingJournalClient.read(this,paired.core(),paired.profile(),start,end,pageSize(),token),null);
            runOnUiThread(()->{
                if(!visible || isFinishing() || request!=generation) return;
                if(!zone.equals(displayZone())) { load(false);return; }
                if(!paired.equals(pairing())) {
                    forgetReturn();clearPages(); busy=false;
                    status.setText("Профиль изменился. Обновите журнал."); return;
                }
                if (requestNutrition && nutritionFocus.allows(nutritionTicket) && hasWindowFocus())
                    showNutrition(view.totals());
                show(view.page());
            });
        });
    }

    private void updateCoreHome() {
        if (coreHome==null) return;
        boolean allowed=visible && resumed && !busy && displayed!=null && matched>0 && hasWindowFocus()
            && !isFinishing() && WorkingJournalClient.isWorkCore(displayed.core());
        coreHome.setVisibility(allowed?View.VISIBLE:View.GONE);
        coreHome.setEnabled(allowed);
    }

    private void openExact(View tapped,WorkingJournalClient.Row row) {
        if(!visible || !resumed || busy || !hasWindowFocus() || isFinishing() || tapped.getParent()!=rows)return;
        var paired=displayed;
        if(paired==null || !paired.equals(pairing()) || refreshCalendar(Instant.now())){load(false);return;}
        if(WorkingJournalClient.openExactDetail(this,paired.core(),row.id())){
            returnAnchor=new ReturnAnchor(paired,day,zone,period,filter,row.id());
            returnSearching=false;
        }else{
            forgetReturn();
            status.setText("Точные подробности недоступны. Обновите журнал.");
        }
    }

    private boolean sameReturnScope(Pairing paired){
        var a=returnAnchor;
        return a!=null && a.pairing().equals(paired) && a.day().equals(day)
            && a.zone().equals(zone) && a.period()==period && a.filter()==filter;
    }

    private void resumeReturn(){
        if(!visible || !resumed || !hasWindowFocus() || busy || isFinishing() || returnAnchor==null)return;
        if(!sameReturnScope(pairing()) || refreshCalendar(Instant.now())){
            forgetReturn();load(false);return;
        }
        if(!returnSearching){
            returnSearching=true;returnPages=RETURN_PAGE_LIMIT;load(false);
        }else if(returnPages>0 && cursor!=null)load(true);
    }

    private void forgetReturn(){returnAnchor=null;returnSearching=false;returnPages=0;}

    private void restoreRow(View node){
        var expected=generation;
        forgetReturn();
        Runnable move=()->{
            if(visible && resumed && hasWindowFocus() && generation==expected && node.getParent()==rows)
                scroll.scrollTo(0,node.getTop());
        };
        node.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
            @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                v.removeOnLayoutChangeListener(this);scroll.post(move);
            }
        });
        scroll.post(move);
    }

    private void openCore() {
        if (coreHome==null || !coreHome.isEnabled() || !visible || !resumed || busy || !hasWindowFocus() || isFinishing()) return;
        var paired=displayed;
        if (paired==null || !WorkingJournalClient.isWorkCore(paired.core()) || !paired.equals(pairing())
            || refreshCalendar(Instant.now())) { load(false); return; }
        var window=JournalLocalDay.window(day,period,zone);
        if (!window.start().isBefore(window.end())) { load(false); return; }
        var anchor=lastMatchingTime;
        long request=++generation, ticket=nutritionFocus.token(), navEpoch=coreNavigationEpoch;
        busy=true; cancelChangeCheck(); updateCoreHome();
        worker.execute(()->{
            var first=WorkingJournalClient.read(this,paired.core(),paired.profile(),window.start(),window.end(),pageSize(),null);
            // A projected page can be empty and still have more raw rows. Prove current
            // access to data with one fresh bounded read from the last displayed match.
            boolean sparse=first.state()==WorkingJournalClient.State.OK && first.rows().isEmpty() && first.next()!=null
                && anchor!=null && !anchor.isBefore(window.start()) && anchor.isBefore(window.end());
            var page=sparse?WorkingJournalClient.read(this,paired.core(),paired.profile(),anchor,window.end(),
                pageSize(),anchor.equals(window.start())?first.next():null):first;
            runOnUiThread(()->{
                if (!visible || isFinishing() || request!=generation) return;
                busy=false;
                if (!resumed || navEpoch!=coreNavigationEpoch || !nutritionFocus.allows(ticket) || !hasWindowFocus()) {
                    updateCoreHome(); scheduleChangeCheck(); return;
                }
                if (!paired.equals(pairing()) || !zone.equals(displayZone())) { load(false); return; }
                if (page.state()!=WorkingJournalClient.State.OK) { show(page); return; }
                if (page.rows().isEmpty()) { load(false); return; }
                if (!WorkingJournalClient.openCoreHome(this,paired.core())) {
                    clearPages();
                    status.setText("Не удалось открыть проверенный CORE. Обновите журнал.");
                }
            });
        });
    }

    private void cancelChangeCheck(){
        if(scroll!=null)scroll.removeCallbacks(checkChange);
    }

    private boolean canCheckChange(){
        return visible && resumed && hasWindowFocus() && !busy && !checkingChange
            && !returnSearching && returnAnchor==null && !isFinishing() && !isDestroyed()
            && displayed!=null && changeTag!=null;
    }

    private void scheduleChangeCheck(){
        cancelChangeCheck();
        if(canCheckChange())scroll.postDelayed(checkChange,CHANGE_CHECK_MS);
    }

    private void checkCurrentChange(){
        if(!canCheckChange())return;
        var paired=displayed;
        if(!paired.equals(pairing()) || refreshCalendar(Instant.now())){load(false);return;}
        var tag=changeTag;
        long atGeneration=generation;
        long atNavigation=coreNavigationEpoch;
        checkingChange=true;
        worker.execute(()->{
            var state=WorkingJournalClient.checkSnapshot(this,paired.core(),paired.profile(),tag);
            runOnUiThread(()->{
                checkingChange=false;
                if(!visible || !resumed || !hasWindowFocus() || isFinishing() || isDestroyed()
                    || atGeneration!=generation || atNavigation!=coreNavigationEpoch
                    || !paired.equals(displayed) || !tag.equals(changeTag)){
                    scheduleChangeCheck();return;
                }
                if(!paired.equals(pairing()) || refreshCalendar(Instant.now())){load(false);return;}
                switch(state){
                    case UNCHANGED -> scheduleChangeCheck();
                    case CHANGED -> refreshAtVisibleRow();
                    case DENIED -> show(WorkingJournalClient.Page.empty(WorkingJournalClient.State.DENIED));
                    case UNAVAILABLE -> show(WorkingJournalClient.Page.empty(WorkingJournalClient.State.UNAVAILABLE));
                }
            });
        });
    }

    private void refreshAtVisibleRow(){
        int top=scroll.getScrollY();
        int bottom=top+scroll.getHeight();
        // Revalidate a bounded number of pages; never reuse views or cursors from the old snapshot.
        for(int i=0;displayed!=null && i<rows.getChildCount();i++){
            var candidate=rows.getChildAt(i);
            if(candidate.getTop()<bottom && candidate.getBottom()>top
                && candidate.getTag() instanceof String id){
                returnAnchor=new ReturnAnchor(displayed,day,zone,period,filter,id);
                returnPages=RETURN_PAGE_LIMIT;returnSearching=true;
                break;
            }
        }
        load(false);
    }

    private void clearPages(){
        cancelChangeCheck();changeTag=null;
        pages.reset();cursor=null;last=null;lastMatchingTime=null;count=meals=injections=matched=0;
        totals.setText("");showNutrition(null);rows.removeAllViews();scroll.scrollTo(0,0);
        updateCoreHome();
    }

    private void showNutrition(WorkingJournalClient.Totals value) {
        if (value==null || (!value.tooMany() && value.meals()==0)) {
            nutrition.setText("");nutritionPanel.setVisibility(View.GONE);return;
        }
        String message=value.tooMany()?"Итоги питания: выберите более короткий период."
            :"Итоги записанного питания за период: углеводы "+nutrient(value.carbs(),"г",value.missingCarbs(),value.meals(),"не указаны")
            +", белки "+nutrient(value.protein(),"г",value.missingProtein(),value.meals(),"не указаны")+", жиры "+nutrient(value.fat(),"г",value.missingFat(),value.meals(),"не указаны")
            +", энергия "+nutrient(value.energy(),"ккал",value.missingEnergy(),value.meals(),"не указана")+".";
        nutrition.setText(message);nutritionPanel.setVisibility(View.VISIBLE);
    }

    private void openNutrition(){
        if(!visible || !resumed || !hasWindowFocus() || isFinishing() || nutritionDialog!=null
            || nutritionPanel.getVisibility()!=View.VISIBLE || displayed==null || !displayed.equals(pairing()))return;
        String full=nutrition.getText().toString();
        if(full.isEmpty())return;
        var dialog=new android.app.AlertDialog.Builder(this).setTitle("Итоги питания за период")
            .setMessage(full).setPositiveButton("Закрыть итоги",null).create();
        nutritionDialog=dialog;
        dialog.setOnDismissListener(ignored->{if(nutritionDialog==dialog)nutritionDialog=null;});
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private static String nutrient(String value,String unit,int missing,int meals,String unset) {
        return value==null ? unset+" в "+missing+" из "+meals+" записей" : value.replace('.',',')+" "+unit;
    }

    private void show(WorkingJournalClient.Page page) {
        busy=false;
        if(page.state()!=WorkingJournalClient.State.OK) {
            forgetReturn();clearPages();
            status.setText(switch(page.state()) {
                case DENIED -> "Нет доступа к журналу.";
                case RESTART -> "Журнал изменился. Нажмите «Обновить».";
                default -> "Журнал недоступен. Проверьте CORE.";
            });
            return;
        }
        if(changeTag!=null && !changeTag.equals(page.changeTag())){
            show(WorkingJournalClient.Page.empty(WorkingJournalClient.State.RESTART));
            return;
        }
        changeTag=page.changeTag();
        if(last!=null && !page.rows().isEmpty()){
            var first=page.rows().get(0);
            int order=last.occurred().compareTo(first.occurred());
            if(order>0 || (order==0 && last.id().compareTo(first.id())>=0)){
                forgetReturn();clearPages();status.setText("Порядок записей изменился. Нажмите «Обновить».");return;
            }
        }
        var accepted=pages.append(page.rows().stream().map(WorkingJournalClient.Row::id).toList(),page.next());
        if(accepted==JournalPageFence.Decision.INVALID){
            forgetReturn();clearPages();status.setText("Журнал вернул повтор. Нажмите «Обновить».");return;
        }
        if(accepted==JournalPageFence.Decision.LIMIT){showLimit();return;}
        long pageMatches=page.rows().stream().filter(this::matches).count();
        int trim=Math.max(0,rows.getChildCount()+(int)pageMatches-VISIBLE_LIMIT);
        if(trim>0)rows.removeViews(0,trim);
        int firstNew=rows.getChildCount();
        boolean exact=displayed!=null && WorkingJournalClient.hasExactDetail(this,displayed.core());
        View returnedRow=null;
        for(var row:page.rows()) {
            var type=row.kind()==WorkingJournalClient.Kind.MEAL;
            if(type)meals++;else injections++;
            ++count;last=row;
            if(!matches(row))continue;
            ++matched;lastMatchingTime=row.occurred();
            TextView label=exact?new Button(this):new TextView(this);
            var local=row.occurred().atZone(zone);
            String title=(period==1?"":local.toLocalDate()+" · ")+TIME.format(local)
                +(row.amendment()==WorkingJournalClient.Amendment.AMENDED?" · Исправлено":"")
                +" · "+(type?"Еда":"Инъекция");
            String visibleLabel=exact?"№"+matched+" · "+title:title;
            label.setText(visibleLabel);
            label.setTag(row.id());
            label.setTextSize(18);
            if(exact){
                label.setContentDescription("Открыть в CORE · "+visibleLabel);
                label.setFilterTouchesWhenObscured(true);
                label.setOnClickListener(v->openExact(v,row));
            }
            rows.addView(label);
            if(exact && returnSearching && returnAnchor!=null && row.id().equals(returnAnchor.factId()))
                returnedRow=label;
        }
        cursor=page.next();
        int shown=rows.getChildCount();
        if(filter!=TypeFilter.ALL){
            if(matched==0)status.setText(cursor==null?"Нет записей выбранного типа.":"На загруженных страницах таких записей нет.");
            else if(matched>shown)status.setText("Подходит записей: "+matched+". На экране "+(matched-shown+1)+"–"+matched+".");
            else status.setText("Подходит записей: "+matched);
        } else if(count>shown){
            status.setText("Загружено: "+count+". На экране записи "+(count-shown+1)+"–"+count+".");
        } else if(count==0){
            status.setText(cursor!=null?"На загруженных страницах записей нет."
                :period==1?"Нет записей за этот день.":"Нет записей за этот период.");
        } else status.setText("Показано записей: "+count);
        if((filter==TypeFilter.ALL?count:matched)>shown && firstNew<shown){
            var node=rows.getChildAt(firstNew);
            scroll.post(()->{if(visible && node.getParent()==rows)scroll.scrollTo(0,node.getTop());});
        }
        if(count!=0)totals.setText("Записи еды: "+meals+" · записи инъекций: "+injections+
            (cursor==null?"":" · пока загружено не всё"));
        if(pages.exhausted(cursor))showLimit();
        else more.setEnabled(cursor!=null);
        updateCoreHome();
        if(returnSearching){
            --returnPages;
            if(returnedRow!=null)restoreRow(returnedRow);
            else if(cursor==null || returnPages<=0 || !exact)forgetReturn();
            else resumeReturn();
        }
        scheduleChangeCheck();
    }
    private void showLimit(){
        forgetReturn();
        cursor=null;more.setEnabled(false);
        status.setText("Загружено записей: "+count+". Выберите более короткий период.");
        totals.setText("Записи еды: "+meals+" · записи инъекций: "+injections+" · загружено не всё");
        updateCoreHome();
    }
}
