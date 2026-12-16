package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Factual record of an injection already administered. No recommendation or action to administer. */
public final class CoreLocalInjectionActivity extends Activity {
    static final String RECORD_RINFAST="org.glukopapa.v4.lite.core.RECORD_RINFAST";
    static final String RECORD_LEVEMIR="org.glukopapa.v4.lite.core.RECORD_LEVEMIR";
    private enum Preset {
        RINFAST("РинФаст",FactCodec.InsulinClass.RAPID),
        LEVEMIR("Левемир",FactCodec.InsulinClass.BASAL);
        final String medication;
        final FactCodec.InsulinClass type;
        Preset(String medication,FactCodec.InsulinClass type){this.medication=medication;this.type=type;}
    }
    private Preset preset;
    private static final Object PENDING_LOCK=new Object();
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private android.content.SharedPreferences pending;
    private TextView status;
    private EditText name,amount;
    private Spinner unit;
    private Button timePick,preview,retry,next;
    private Instant selectedAt;
    private java.time.ZoneId selectedZone;
    private volatile long generation;
    private volatile boolean foreground;
    private boolean busy;
    private Attempt reviewed;
    private AlertDialog activeConfirmation;

    private record MealLink(String id,long epoch,long revision,long sequence){
        MealLink {
            if(id==null || !id.matches("[a-f0-9-]{36}") || epoch<0 || revision<1 || sequence<0)
                throw new IllegalArgumentException("Invalid saved meal link");
        }
        CoreFactLedger.MealLinkFence fence(){return new CoreFactLedger.MealLinkFence(new CoreFactLedger.Head(epoch,revision),sequence);}
    }
    private MealLink selectedMeal;
    private record Attempt(String id,long epoch,String medication,BigDecimal units,FactCodec.InsulinClass type,Instant at,Instant confirmed,String zone,MealLink link){
        Attempt{
            if(id==null || !id.matches("[a-f0-9-]{36}") || epoch<0 || medication==null || medication.isBlank()
                || medication.length()>120 || units==null || units.signum()<=0 || type==null || at==null || zone==null)
                throw new IllegalArgumentException("Invalid local injection");
            if(link!=null && link.epoch()!=epoch)throw new IllegalArgumentException("Changed journal epoch");
            units=new BigDecimal(units.toPlainString());java.time.ZoneId.of(zone);
            if(confirmed!=null && confirmed.isBefore(at))throw new IllegalArgumentException("Confirmation before event");
        }
        FactCodec.Injection injection(){return new FactCodec.Injection(medication,type,units,link==null?null:link.id());}
    }
    private boolean ownerReady(){
        return WorkLedgerMode.functional() && WorkLedgerMode.canStart(this) && new WorkingOwnerState(this).ready();
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!ownerReady()){finish();return;}
        try{
            var i=getIntent();
            if("local-linked-injection".equals(i.getAction()))
                selectedMeal=new MealLink(i.getStringExtra("meal-id"),i.getLongExtra("meal-epoch",-1),
                    i.getLongExtra("meal-revision",-1),i.getLongExtra("meal-sequence",-1));
            else {
                if(i.getExtras()!=null){finish();return;}
                if(RECORD_RINFAST.equals(i.getAction()))preset=Preset.RINFAST;
                else if(RECORD_LEVEMIR.equals(i.getAction()))preset=Preset.LEVEMIR;
                else if(i.getAction()!=null){finish();return;}
            }
        }catch(RuntimeException malformed){finish();return;}
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        pending=getSharedPreferences("private-local-injection-attempt",MODE_PRIVATE);
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var heading=new TextView(this);heading.setText(preset==null?"Записать сделанную инъекцию":"Записать "+preset.medication);heading.setTextSize(23);body.addView(heading);
        var note=new TextView(this);note.setText("Только запись уже сделанной инъекции. Доза не рассчитывается.");body.addView(note);
        if(selectedMeal!=null){
            var linked=new TextView(this);linked.setText("Код выбранной записи еды: "+selectedMeal.id());body.addView(linked);
        }
        if(preset==null){
            name=field(body,"Название уже введённого препарата",120,false);
        }else{
            var selected=new TextView(this);
            selected.setText("Препарат: "+preset.medication+" · "+(preset.type==FactCodec.InsulinClass.RAPID?"быстрый":"базальный"));
            body.addView(selected);
        }
        amount=field(body,"Количество уже введённого, ЕД",15,true);
        if(preset==null){
            unit=new Spinner(this);unit.setContentDescription("Тип введённого инсулина");
            var choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"Тип не выбран","Быстрый","Базальный"});
            choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);unit.setAdapter(choices);body.addView(unit);
        }
        timePick=button(body,"Указать фактическое время",this::pickTime);
        preview=button(body,"Проверить запись инъекции",()->prepare(null));
        retry=button(body,"Проверить сохранённую попытку",()->{if(reviewed!=null)prepare(reviewed);});
        next=button(body,"Новая запись",this::newEntry);
        status=new TextView(this);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(status);
        var sc=new ScrollView(this);sc.addView(body);setContentView(sc);body.requestApplyInsets();
    }
    private EditText field(LinearLayout body,String hint,int limit,boolean decimal){
        var x=new EditText(this);x.setHint(hint);x.setContentDescription(hint);x.setSingleLine(true);x.setSaveEnabled(false);
        x.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(limit)});
        if(decimal)ExactDecimalField.configure(x);
        body.addView(x);return x;
    }
    private Button button(LinearLayout body,String label,Runnable action){
        var b=new Button(this);b.setText(label);b.setFilterTouchesWhenObscured(true);b.setEnabled(false);
        b.setOnClickListener(v->{if(foreground&&!busy&&ownerReady())action.run();});body.addView(b);return b;
    }
    @Override protected void onResume(){super.onResume();foreground=true;if(pending!=null)readLatest();}
    @Override protected void onPause(){
        foreground=false;generation++;
        var closing=activeConfirmation;activeConfirmation=null;
        if(closing!=null)closing.dismiss();
        var picker=activePicker;activePicker=null;if(picker!=null)picker.dismiss();
        selectedAt=null;selectedZone=null;if(timePick!=null)timePick.setText("Указать фактическое время");
        super.onPause();
    }
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private AlertDialog activePicker;
    private void pickTime(){
        final long phase=generation;
        var zone=java.time.ZoneId.systemDefault();
        var today=java.time.ZonedDateTime.now(zone);
        var date=new android.app.DatePickerDialog(this,(view,y,m,d)->{
            if(!foreground||phase!=generation||!zone.equals(java.time.ZoneId.systemDefault()))return;
            var day=java.time.LocalDate.of(y,m+1,d);
            var time=new android.app.TimePickerDialog(this,(tv,h,min)->{
                if(!foreground||phase!=generation||!zone.equals(java.time.ZoneId.systemDefault()))return;
                var local=day.atTime(h,min);
                var offsets=zone.getRules().getValidOffsets(local);
                if(offsets.size()!=1||local.toInstant(offsets.get(0)).isAfter(Instant.now())){
                    selectedAt=null;selectedZone=null;timePick.setText("Указать фактическое время");
                    status.setText("Время не подтверждено: оно неоднозначно или ещё не наступило.");return;
                }
                selectedAt=local.toInstant(offsets.get(0));selectedZone=zone;
                timePick.setText("Время: "+wall(selectedAt,zone));
            },today.getHour(),today.getMinute(),true);
            showPicker(time);
        },today.getYear(),today.getMonthValue()-1,today.getDayOfMonth());
        date.getDatePicker().setMaxDate(System.currentTimeMillis());
        showPicker(date);
    }
    private void showPicker(AlertDialog dialog){
        if(activePicker!=null&&activePicker.isShowing())activePicker.dismiss();
        activePicker=dialog;
        dialog.setOnDismissListener(d->{if(activePicker==dialog)activePicker=null;});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }
    private static String wall(Instant at,java.time.ZoneId zone){
        return java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm XXX").withZone(zone).format(at);
    }
    private Attempt loadPending(){
        if(!pending.contains("id"))return null;
        MealLink link=null;
        if(pending.contains("meal-id")||pending.contains("meal-epoch")||pending.contains("meal-revision")||pending.contains("meal-sequence"))
            link=new MealLink(pending.getString("meal-id",null),pending.getLong("meal-epoch",-1),
                pending.getLong("meal-revision",-1),pending.getLong("meal-sequence",-1));
        return new Attempt(pending.getString("id",""),pending.getLong("epoch",-1),pending.getString("medication",""),
            new BigDecimal(pending.getString("units","")),FactCodec.InsulinClass.valueOf(pending.getString("class","")),
            Instant.parse(pending.getString("at","")),Instant.parse(pending.getString("confirmed","")),pending.getString("zone",""),link);
    }
    private boolean store(Attempt a){
        var edit=pending.edit().putString("id",a.id()).putLong("epoch",a.epoch()).putString("medication",a.medication())
            .putString("units",a.units().toPlainString()).putString("class",a.type().name()).putString("at",a.at().toString())
            .putString("confirmed",a.confirmed().toString()).putString("zone",a.zone());
        if(a.link()!=null)edit.putString("meal-id",a.link().id()).putLong("meal-epoch",a.link().epoch())
            .putLong("meal-revision",a.link().revision()).putLong("meal-sequence",a.link().sequence());
        return edit.commit();
    }
    private CoreFactLedger.Status readState(CoreFactLedger ledger,Attempt a){
        var head=ledger.head(WorkingOwnerState.PROFILE);
        if(head==null || head.epoch()!=a.epoch())return CoreFactLedger.Status.STALE_EPOCH;
        var state=ledger.lookup(new CoreFactLedger.Scope(WorkingOwnerState.PROFILE,"M03",a.epoch(),a.id())).status();
        return state==CoreFactLedger.Status.NOT_FOUND && a.link()!=null &&
            !ledger.mealLinkStillCurrent(WorkingOwnerState.PROFILE,a.link().id(),a.link().fence())
            ?CoreFactLedger.Status.INVALID_MEAL_LINK:state;
    }
    private void controls(boolean free,boolean mayRetry,boolean mayClear){
        if(name!=null)name.setEnabled(free);
        if(unit!=null)unit.setEnabled(free);
        amount.setEnabled(free);timePick.setEnabled(free);preview.setEnabled(free);
        retry.setVisibility(mayRetry?View.VISIBLE:View.GONE);retry.setEnabled(mayRetry);
        next.setVisibility(mayClear?View.VISIBLE:View.GONE);next.setEnabled(mayClear);
    }
    private void readLatest(){
        long ticket=++generation;busy=true;controls(false,false,false);
        io.execute(()->{
            Attempt a=null;CoreFactLedger.Status st=null;boolean ok=false;
            synchronized(PENDING_LOCK){
                try(var ledger=new CoreFactLedger(this)){
                    a=loadPending();
                    st=a==null?(selectedMeal!=null && !ledger.mealLinkStillCurrent(WorkingOwnerState.PROFILE,selectedMeal.id(),selectedMeal.fence())
                        ?CoreFactLedger.Status.INVALID_MEAL_LINK:null):readState(ledger,a);
                    ok=true;
                }catch(RuntimeException refused){}
            }
            var found=a;var state=st;var confirmed=ok;
            runOnUiThread(()->{if(ticket==generation&&foreground&&!isFinishing())render(found,state,confirmed);});
        });
    }
    private void render(Attempt a,CoreFactLedger.Status st,boolean ok){
        busy=false;reviewed=a;
        if(!ok){controls(false,false,false);status.setText("Запись не подтверждена. Проверьте журнал. Не повторяйте инъекцию из-за статуса приложения.");return;}
        if(a==null){
            boolean stale=st==CoreFactLedger.Status.INVALID_MEAL_LINK;
            controls(!stale,false,false);status.setText(stale?"Связанная запись еды изменилась. Вернитесь в журнал.":"");return;
        }
        if(st==CoreFactLedger.Status.COMMITTED){controls(false,false,true);status.setText("Запись сохранена в журнале.");}
        else if(st==CoreFactLedger.Status.NOT_FOUND){controls(false,true,false);status.setText("Сохранение не найдено в журнале. Препарат в сохранённой попытке: "+a.medication()+". Повтор касается записи, не инъекции.");}
        else if(st==CoreFactLedger.Status.INVALID_MEAL_LINK){controls(false,false,true);status.setText("Связанная запись еды изменилась. Инъекция не записана.");}
        else if(st==CoreFactLedger.Status.STALE_EPOCH){controls(false,false,true);status.setText("Журнал изменился. Старая попытка не будет записана. Проверьте журнал.");}
        else{controls(false,false,false);status.setText("Не удалось подтвердить состояние записи. Проверьте журнал.");}
    }
    private void prepare(Attempt prior){
        if(!foreground || busy || activeConfirmation!=null)return;
        final long reviewGeneration=generation;
        final long reviewedElapsed=android.os.SystemClock.elapsedRealtime();
        final Instant reviewedWall=Instant.now();
        final Attempt a;
        try{
            if(prior!=null)a=prior;
            else{
                long epoch=CoreMealWorkflowActivity.activeEpoch(this);
                int chosen=preset==null?unit.getSelectedItemPosition():0;
                if((preset==null&&chosen<1)||selectedAt==null||selectedZone==null||!selectedZone.equals(java.time.ZoneId.systemDefault()))
                    throw new IllegalArgumentException();
                String medication=preset==null?name.getText().toString().strip():preset.medication;
                var type=preset==null?(chosen==1?FactCodec.InsulinClass.RAPID:FactCodec.InsulinClass.BASAL):preset.type;
                a=new Attempt(UUID.randomUUID().toString(),epoch,medication,
                    new BigDecimal(amount.getText().toString().strip().replace(',','.')).stripTrailingZeros(),
                    type,selectedAt,null,selectedZone.getId(),selectedMeal);
            }
            a.injection();
        }catch(RuntimeException invalid){status.setText("Укажите уже введённый препарат, тип, количество и фактическое время.");return;}
        var at=wall(a.at(),java.time.ZoneId.of(a.zone()));
        var dialog=new AlertDialog.Builder(this).setTitle("Подтвердить запись сделанной инъекции")
            .setMessage(a.medication()+" · "+(a.type()==FactCodec.InsulinClass.RAPID?"быстрый":"базальный")+" · "+a.units().toPlainString()+" ЕД"
                 +(a.link()==null?"":"\nКод связанной еды: "+a.link().id())
                 +"\nФактическое время: "+at+"\nДоза не рассчитывается. Записывается только уже сделанная инъекция.")
            .setNegativeButton("Отмена",null).setPositiveButton("Записать факт",null).create();
        activeConfirmation=dialog;
        dialog.setOnDismissListener(d->{if(activeConfirmation==dialog)activeConfirmation=null;});
        dialog.show();
        var yes=dialog.getButton(AlertDialog.BUTTON_POSITIVE);yes.setFilterTouchesWhenObscured(true);
        yes.setOnTouchListener((v,e)->(e.getFlags()&(android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED
            |android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        yes.setOnClickListener(v->{
            if(reviewGeneration!=generation||activeConfirmation!=dialog||busy||!foreground||!ownerReady()
                ||!dialog.isShowing()||dialog.getWindow()==null||!dialog.getWindow().getDecorView().hasWindowFocus())return;
            try{
                var now=LocalMealConfirmationClock.checked(reviewedWall,reviewedElapsed,Instant.now(),android.os.SystemClock.elapsedRealtime());
                if(prior==null&&!java.time.ZoneId.systemDefault().getId().equals(a.zone()))throw new IllegalArgumentException();
                var confirmed=prior==null?new Attempt(a.id(),a.epoch(),a.medication(),a.units(),a.type(),a.at(),now,a.zone(),a.link()):a;
                dialog.dismiss();submit(confirmed,prior!=null);
            }catch(IllegalArgumentException changed){dialog.dismiss();status.setText("Подтверждение устарело или время изменилось. Проверьте запись заново.");}
        });
    }
    private void submit(Attempt a,boolean retrying){
        long ticket=++generation;busy=true;controls(false,false,false);status.setText("Проверяю запись…");
        io.execute(()->{
            synchronized(PENDING_LOCK){
                synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK){
                    try(var ledger=new CoreFactLedger(this)){
                        var present=loadPending();
                        if(ticket==generation&&foreground&&ownerReady()&&readState(ledger,a)==CoreFactLedger.Status.NOT_FOUND
                            && (retrying?a.equals(present):(present==null&&store(a)))){
                            if(ticket==generation&&foreground&&ownerReady()){
                                var scope=new ConfirmedFactWriter.VerifiedScope(WorkingOwnerState.PROFILE,a.epoch(),ConfirmedFactWriter.Role.M03);
                                new ConfirmedFactWriter(ledger).confirmInjection(scope,a.id(),a.at(),a.confirmed(),a.injection(),a.link()==null?null:a.link().fence());
                            }
                        }
                    }catch(RuntimeException refused){}
                }
            }
            runOnUiThread(()->{if(ticket==generation&&foreground&&!isFinishing())readLatest();});
        });
    }
    private void newEntry(){
        if(reviewed==null)return;
        var expected=reviewed;
        long ticket=++generation;busy=true;controls(false,false,false);
        io.execute(()->{
            synchronized(PENDING_LOCK){
                try(var ledger=new CoreFactLedger(this)){
                    var a=loadPending();
                    if(ticket==generation && foreground && ownerReady() && expected.equals(a)){
                        var st=readState(ledger,a);
                        if(st==CoreFactLedger.Status.COMMITTED||st==CoreFactLedger.Status.STALE_EPOCH||st==CoreFactLedger.Status.INVALID_MEAL_LINK)pending.edit().clear().commit();
                    }
                }catch(RuntimeException refused){}
            }
            runOnUiThread(()->{if(ticket==generation&&foreground&&!isFinishing()){
                if(selectedMeal!=null){finish();return;}
                if(name!=null)name.setText("");
                amount.setText("");
                if(unit!=null)unit.setSelection(0);
                selectedAt=null;selectedZone=null;
                timePick.setText("Указать фактическое время");readLatest();
            }});
        });
    }
}
