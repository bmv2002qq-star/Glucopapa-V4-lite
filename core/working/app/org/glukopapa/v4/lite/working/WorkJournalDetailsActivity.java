package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Local owner only: no new IPC, record mutation, inference, or treatment advice. */
public final class WorkJournalDetailsActivity extends Activity {
    private final java.util.concurrent.ExecutorService io=java.util.concurrent.Executors.newSingleThreadExecutor();
    private LinearLayout records;
    private TextView status;
    private Button older,newer,more,refresh;
    private WorkingOwnerState owner;
    private long generation;
    private LocalDate selected;
    private ZoneId zone;
    private WorkingJournalReader.Continuation cursor;
    private CoreFactLedger.Head visibleHead;
    private boolean reading,foreground;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner=new WorkingOwnerState(this);
        if(!owner.ready()){finish();return;}
        zone=ZoneId.systemDefault();selected=LocalDate.now(zone);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var sc=new ScrollView(this);var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);sc.addView(root);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            root.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=line(root,"Подробности журнала");title.setTextSize(24);
        status=line(root,"");
        var nav=new LinearLayout(this);root.addView(nav);
        older=button(nav,"Предыдущий день",()->{selected=selected.minusDays(1);reset();});
        newer=button(nav,"Следующий день",()->{if(selected.isBefore(LocalDate.now(zone))){selected=selected.plusDays(1);reset();}});
        for(var b:new Button[]{older,newer})b.setLayoutParams(new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
        refresh=button(root,"Обновить день",this::reset);
        records=new LinearLayout(this);records.setOrientation(LinearLayout.VERTICAL);root.addView(records);
        more=button(root,"Следующая страница",()->fetch(false));
        setContentView(sc);root.requestApplyInsets();
    }

    @Override protected void onResume(){super.onResume();foreground=true;if(records!=null)reset();}
    @Override protected void onStop(){
        generation++;cursor=null;visibleHead=null;reading=false;
        if(records!=null){records.removeAllViews();status.setText("");}
        super.onStop();
    }
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private void reset(){++generation;cursor=null;visibleHead=null;reading=false;fetch(true);}
    private void controls(){
        older.setEnabled(!reading);newer.setEnabled(!reading&&selected.isBefore(LocalDate.now(zone)));
        refresh.setEnabled(!reading);more.setEnabled(!reading&&cursor!=null);
    }

    private void fetch(boolean initial) {
        if(reading || !owner.ready() || (!initial && cursor==null))return;
        reading=true;records.removeAllViews();status.setText(selected+" · Читаю журнал…");controls();
        long token=generation;var date=selected;var continuation=cursor;
        io.execute(()->{
            WorkingJournalReader.Page page=null;CoreFactLedger.Head head=null;
            try(var ledger=new CoreFactLedger(this)){
                var profile=WorkingOwnerState.PROFILE;head=ledger.head(profile);
                if(head!=null)page=new WorkingJournalReader(ledger).page(
                    new WorkingJournalReader.ReadScope(profile,head.epoch()),
                    new WorkingJournalReader.Query(date.atStartOfDay(zone).toInstant(),
                        date.plusDays(1).atStartOfDay(zone).toInstant(),25),continuation);
            }catch(RuntimeException ignored){}
            var view=page;var exact=head;
            runOnUiThread(()->{
                if(token!=generation || !owner.ready() || isFinishing() || isDestroyed())return;
                reading=false;
                if(view==null || view.status()!=WorkingJournalReader.Status.OK || exact.revision()!=view.revision()){
                    cursor=null;visibleHead=null;status.setText(date+" · Журнал недоступен или изменился. Обновите день.");
                } else {
                    cursor=view.next();visibleHead=exact;
                    status.setText(date+(view.facts().isEmpty()?" · За этот день нет записей.":" · Подтверждённые записи"));
                    for(var f:view.facts()){
                        var type=f.payload() instanceof WorkingFactPayload.InjectionFact inj
                            ? (inj.injection().insulinClass()==FactCodec.InsulinClass.RAPID?"Инъекция · быстрый":"Инъекция · базальный")
                            : "Еда";
                        button(records,type+" · "+DateTimeFormatter.ofPattern("HH:mm").format(f.occurred().atZone(zone)),
                            ()->openDetail(f,token,exact));
                    }
                }
                controls();
            });
        });
    }

    private void openDetail(WorkingJournalReader.Fact fact,long pageToken,CoreFactLedger.Head head) {
        if(reading || pageToken!=generation || !Objects.equals(head,visibleHead))return;
        reading=true;controls();
        io.execute(()->{
            boolean valid=false;
            try(var ledger=new CoreFactLedger(this)){valid=head.equals(ledger.head(WorkingOwnerState.PROFILE));}
            catch(RuntimeException ignored){}
            boolean show=valid;
            runOnUiThread(()->{
                if(pageToken!=generation || isFinishing() || isDestroyed() || !owner.ready())return;
                reading=false;controls();
                if(!show){cursor=null;visibleHead=null;records.removeAllViews();controls();
                    status.setText(selected+" · Журнал изменился. Обновите день.");return;}
                detailDialog(fact);
            });
        });
    }

    private android.app.AlertDialog active;
    @Override protected void onPause(){
        foreground=false;
        if(active!=null){active.dismiss();active=null;}
        super.onPause();
    }
    private void detailDialog(WorkingJournalReader.Fact fact) {
        if(active!=null && active.isShowing())return;
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        line(body,"Подтверждено: "+DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(fact.confirmed().atZone(zone)));
        if(fact.payload() instanceof WorkingFactPayload.MealFact f) {
            line(body,"Код записи еды: "+fact.id()).setTextIsSelectable(true);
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
                line(body,"Записанная порция: "+item.portion().toPlainString()+" "+(item.unit()==FactCodec.Unit.G?"г":"мл"));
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
                button(body,"Открыть связанную запись еды",()->openLinkedMeal(fact));
            }
        }
        var scroll=new ScrollView(this);scroll.addView(body);
        var d=new android.app.AlertDialog.Builder(this).setTitle("Подтверждённая запись").setView(scroll)
            .setPositiveButton("Закрыть",null).create();
        active=d;if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
    }

    private void openLinkedMeal(WorkingJournalReader.Fact injection){
        if(reading || visibleHead==null || !owner.ready())return;
        long ticket=generation;var expected=visibleHead;
        if(active!=null){active.dismiss();active=null;}
        reading=true;controls();
        io.execute(()->{
            WorkingJournalReader.Fact found=null;
            try(var ledger=new CoreFactLedger(this)){
                var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,expected.epoch());
                found=new WorkingJournalReader(ledger).linkedMeal(scope,expected,injection.id());
                if(!expected.equals(ledger.head(WorkingOwnerState.PROFILE)))found=null;
            }catch(RuntimeException ignored){}
            var target=found;
            runOnUiThread(()->{
                if(!foreground || ticket!=generation || !owner.ready() || isFinishing() || isDestroyed())return;
                reading=false;
                if(target==null){
                    cursor=null;visibleHead=null;records.removeAllViews();controls();
                    status.setText("Связанная запись недоступна или журнал изменился. Обновите день.");return;
                }
                controls();detailDialog(target);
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
