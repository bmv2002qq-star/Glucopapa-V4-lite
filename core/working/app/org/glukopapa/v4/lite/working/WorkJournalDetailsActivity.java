package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.os.Bundle;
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
    private ZoneId zone;
    private WorkingJournalReader.Continuation cursor;
    private CoreFactLedger.Head visibleHead;
    private long visibleSequence;
    private boolean reading,foreground;
    private WorkingJournalLinkGrant.Exact linked;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner=new WorkingOwnerState(this);
        if(!owner.ready()){finish();return;}
        zone=ZoneId.systemDefault();selected=LocalDate.now(zone);
        if(state!=null){
            try{
                var saved=LocalDate.parse(state.getString("selected-journal-day",selected.toString()));
                if(!saved.isAfter(selected))selected=saved;
            }catch(java.time.DateTimeException ignored){}
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var sc=new ScrollView(this);var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);sc.addView(root);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            root.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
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
        status=line(root,"");
        var nav=new LinearLayout(this);root.addView(nav);
        older=button(nav,"Предыдущий день",()->stepDay(-1));
        newer=button(nav,"Следующий день",()->stepDay(1));
        for(var b:new Button[]{older,newer})b.setLayoutParams(new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
        var dates=new LinearLayout(this);root.addView(dates);
        calendar=button(dates,"Выбрать дату",this::chooseDay);
        today=button(dates,"Сегодня",()->selectDay(LocalDate.now(ZoneId.systemDefault())));
        for(var b:new Button[]{calendar,today})b.setLayoutParams(new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
        refresh=button(root,"Обновить день",this::reset);
        nutrition=button(root,"Итоги питания",this::chooseNutrition);
        records=new LinearLayout(this);records.setOrientation(LinearLayout.VERTICAL);root.addView(records);
        more=button(root,"Следующая страница",()->fetch(false));
        setContentView(sc);root.requestApplyInsets();
    }

    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(linked!=null)openJournalLink();
        else if(records!=null)reset();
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
        var day=selected.plusDays(offset);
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
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private void reset(){
        refreshZone();++generation;cursor=null;visibleHead=null;reading=false;fetch(true);
    }
    private void controls(){
        older.setEnabled(!reading);newer.setEnabled(!reading&&selected.isBefore(LocalDate.now(zone)));
        refresh.setEnabled(!reading);more.setEnabled(!reading&&cursor!=null);
        nutrition.setEnabled(!reading&&visibleHead!=null);
        calendar.setEnabled(!reading);today.setEnabled(!reading&&!selected.equals(LocalDate.now(zone)));
    }

    private void fetch(boolean initial) {
        if(!initial && refreshZone()){reset();return;}
        if(reading || !owner.ready() || (!initial && cursor==null))return;
        reading=true;records.removeAllViews();status.setText(selected+" · Читаю журнал…");controls();
        long token=generation;var date=selected;var continuation=cursor;var timeZone=zone;
        io.execute(()->{
            WorkingJournalReader.Page page=null;CoreFactLedger.Head head=null;
            try(var ledger=new CoreFactLedger(this)){
                var profile=WorkingOwnerState.PROFILE;head=ledger.head(profile);
                if(head!=null)page=journalReader(ledger).page(
                    new WorkingJournalReader.ReadScope(profile,head.epoch()),
                    new WorkingJournalReader.Query(date.atStartOfDay(timeZone).toInstant(),
                        date.plusDays(1).atStartOfDay(timeZone).toInstant(),25),continuation);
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
                    status.setText(date+pageStatus(view.facts().isEmpty(),continuation!=null,view.next()!=null));
                    for(var f:view.facts()){
                        var type=f.payload() instanceof WorkingFactPayload.InjectionFact inj
                            ? (inj.injection().insulinClass()==FactCodec.InsulinClass.RAPID?"Инъекция · быстрый":"Инъекция · базальный")
                            : "Еда";
                        var local=f.occurred().atZone(timeZone);
                        var title=type+" · "+DateTimeFormatter.ofPattern("HH:mm").format(local);
                        var caption=DateTimeFormatter.ofPattern("HH:mm:ss").format(local)+rowCaption(f.payload());
                        var select=button(records,title,()->openDetail(f,token,exact,view.correctionSequence()));
                        select.setContentDescription(title+". "+caption);
                        var subtitle=line(records,caption);
                        subtitle.setSingleLine(true);
                        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        subtitle.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    }
                }
                controls();
            });
        });
    }

    private static String pageStatus(boolean empty,boolean continuation,boolean hasNext) {
        if(!empty)return " · Подтверждённые записи";
        if(hasNext)return " · На этой странице записей нет. Есть следующая страница.";
        return continuation?" · На этой странице записей нет. Следующей страницы нет."
            :" · За этот день нет записей.";
    }

    // Local owner context only; never include a quantity, record code, or a new data read.
    private static String rowCaption(WorkingFactPayload.Payload payload) {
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
        active=dialog;if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private void calculateNutrition(int days){
        if(!foreground || reading || visibleHead==null || !owner.ready())return;
        if(refreshZone()){reset();return;}
        long token=generation;
        var head=visibleHead;long sequence=visibleSequence;var endDay=selected;var first=endDay.minusDays(days-1);var timeZone=zone;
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
                var dialog=new android.app.AlertDialog.Builder(this).setTitle("Итоги записанного питания")
                    .setView(scroll).setPositiveButton("Закрыть",null).create();
                active=dialog;if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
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
        if(linked!=null && !isFinishing())finish();
        super.onPause();
    }
    private void detailDialog(WorkingJournalReader.Fact fact,java.util.Map<String,java.math.BigDecimal> original,
                              CoreFactLedger.Head head,long sequence,boolean canCorrect) {
        detailDialog(fact,original,head,sequence,canCorrect,null);
    }
    private void detailDialog(WorkingJournalReader.Fact fact,java.util.Map<String,java.math.BigDecimal> original,
                              CoreFactLedger.Head head,long sequence,boolean correctionAllowed,Runnable returnToInjection) {
        boolean canCorrect=correctionAllowed && !READ_ONLY.equals(getIntent().getAction());
        if(active!=null && active.isShowing())return;
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        if(fact.amended())line(body,"Запись исправлена. Показаны значения с учётом поправки.");
        line(body,(fact.amended()?"Исходная запись подтверждена: ":"Подтверждено: ")+
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(fact.confirmed().atZone(zone)));
        if(fact.payload() instanceof WorkingFactPayload.MealFact f) {
            line(body,"Код записи еды: "+fact.id()).setTextIsSelectable(true);
            if(returnToInjection==null && (linked==null || linked.id().equals(fact.id()))){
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
                if(linked==null)button(body,"Открыть связанную запись еды",()->openLinkedMeal(fact));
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
        active=d;if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(linked!=null)d.setOnDismissListener(ignored->{
            if(active==d)active=null;
            if(returnToInjection!=null && foreground && !isFinishing() && !isDestroyed())returnToInjection.run();
            else finish();
        });
        if(canCorrect)d.setButton(android.app.AlertDialog.BUTTON_NEUTRAL,
            linked==null?"Исправить запись":"Начать поправку в CORE",(dialog,which)->{});
        d.show();
        if(canCorrect){
            var edit=d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
            edit.setFilterTouchesWhenObscured(true);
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
                controls();detailDialog(target,verifiedOriginal,expected,sequence,correction);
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
