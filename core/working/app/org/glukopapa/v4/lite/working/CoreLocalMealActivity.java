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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.contract.FactCodec;

/** A local owner explicitly records a measured meal. No plan, dose, or estimate enters this route. */
public final class CoreLocalMealActivity extends Activity {
    private static final Object PENDING_LOCK=OwnerMealSubmission.PENDING_LOCK;
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private android.content.SharedPreferences pending;
    private TextView status;
    private EditText name,amount;
    private Spinner unit;
    private Button preview,retry,next;
    private volatile long generation;
    private volatile boolean foreground;
    private boolean busy;
    private Attempt reviewed;
    private PlanFactContext planContext;
    private String q17Review;
    private TextView planNote;
    private AlertDialog activeConfirmation;

    private record Attempt(String id,long epoch,String food,BigDecimal portion,FactCodec.Unit unit,Instant at,Instant confirmed,String planLink,String sessionReview){
        Attempt{
            if(id==null || !id.matches("[a-f0-9-]{36}") || epoch<0 || food==null || food.isBlank()
                || food.length()>120 || portion==null || portion.signum()<=0 || unit==null || at==null)
                throw new IllegalArgumentException("Invalid local meal");
            portion=new BigDecimal(portion.toPlainString());
            if(confirmed!=null && confirmed.isBefore(at))throw new IllegalArgumentException("Confirmation before event");
            if(planLink!=null && PlanFactContext.linkedRevision(planLink)<1)throw new IllegalArgumentException("Invalid plan link");
            if(sessionReview!=null&&(planLink==null||!sessionReview.matches("[a-f0-9-]{36}:[a-f0-9-]{36}")))
                throw new IllegalArgumentException("Invalid review scope");
        }
        String ledgerRequest(){
            if(sessionReview==null)return id;
            // The ledger receipt and its archive now carry the session and the operation atomically.
            // The review's second UUID is authority fencing, not the per-meal operation ID.
            String session=sessionReview.substring(0,36);
            String operation=UUID.fromString(id).toString();
            if(!UUID.fromString(session).toString().equals(session)||!operation.equals(id))
                throw new IllegalArgumentException("Noncanonical Q17 operation");
            return "q17:"+session+":"+operation;
        }
        FactCodec.Meal meal(){
            var unknown=new FactCodec.Nutrients(null,null,null,null);
            return new FactCodec.Meal(List.of(new FactCodec.MealLine("local-row",food,"manual-record","1",
                unit,portion,unknown)),planLink);
        }
    }
    private boolean ownerReady(){
        return WorkLedgerMode.functional() && WorkLedgerMode.canStart(this) && new WorkingOwnerState(this).ready();
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!ownerReady()){finish();return;}
        try{planContext=PlanFactContext.from(getIntent());q17Review=getIntent().getStringExtra("q17-review");
            if(q17Review!=null&&(planContext==null||!q17Review.matches("[a-f0-9-]{36}:[a-f0-9-]{36}")))throw new IllegalArgumentException();}catch(IllegalArgumentException invalid){finish();return;}
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        pending=getSharedPreferences("private-local-meal-attempt",MODE_PRIVATE);
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var heading=new TextView(this);heading.setText("Записать съеденное");heading.setTextSize(23);body.addView(heading);
        var note=new TextView(this);note.setText("Введите фактически съеденную порцию. Черновик плана не изменится.");body.addView(note);
        planNote=new TextView(this);body.addView(planNote);
        name=field(body,"Что съели",120,false);amount=field(body,"Сколько съели",15,true);
        unit=new Spinner(this);unit.setContentDescription("Единица съеденной порции");
        var choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"Единица порции","Граммы","Миллилитры"});
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);unit.setAdapter(choices);body.addView(unit);
        preview=button(body,"Проверить запись",()->prepare(null));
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
        super.onPause();
    }
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private Attempt loadPending(){
        if(!pending.contains("id"))return null;
        return new Attempt(pending.getString("id",""),pending.getLong("epoch",-1),pending.getString("food",""),
            new BigDecimal(pending.getString("portion","")),FactCodec.Unit.valueOf(pending.getString("unit","")),
            Instant.parse(pending.getString("at","")),Instant.parse(pending.getString("confirmed","")),pending.getString("plan-link",null),pending.getString("q17-review",null));
    }
    private boolean store(Attempt a){
        return pending.edit().putString("id",a.id()).putLong("epoch",a.epoch()).putString("food",a.food())
            .putString("portion",a.portion().toPlainString()).putString("unit",a.unit().name()).putString("at",a.at().toString())
            .putString("confirmed",a.confirmed().toString()).putString("plan-link",a.planLink()).putString("q17-review",a.sessionReview()).commit();
    }
    private CoreFactLedger.Status readState(CoreFactLedger ledger,Attempt a){
        var head=ledger.head(WorkingOwnerState.PROFILE);
        if(head==null || head.epoch()!=a.epoch())return CoreFactLedger.Status.STALE_EPOCH;
        return ledger.lookup(new CoreFactLedger.Scope(WorkingOwnerState.PROFILE,"M02",a.epoch(),a.ledgerRequest())).status();
    }
    private boolean currentQ17(String scope,String link,long epoch){
        if(scope==null)return true;
        if(link==null)return false;
        synchronized(PrivateMealPlan.FACT_CONTEXT_FENCE){
            var parts=link.split(":",-1);
            if(parts.length!=4||!"local-plan-v1".equals(parts[0]))return false;
            var context=new PlanFactContext(Long.parseLong(parts[1]),Long.parseLong(parts[2]),parts[3]);
            if(context.epoch()!=epoch||!context.factualLink().equals(link)||!context.matches(this))return false;
            var pinned=new SessionReviewStore(this).reopen(new SessionReviewStore.Plan(
                WorkingOwnerState.PROFILE,context.epoch(),context.revision(),context.digest()));
            return pinned!=null&&scope.equals(pinned.session().toString()+":"+pinned.request());
        }
    }
    private void controls(boolean free,boolean mayRetry,boolean mayClear){
        name.setEnabled(free);amount.setEnabled(free);unit.setEnabled(free);preview.setEnabled(free);
        retry.setVisibility(mayRetry?View.VISIBLE:View.GONE);retry.setEnabled(mayRetry);
        next.setVisibility(mayClear?View.VISIBLE:View.GONE);next.setEnabled(mayClear);
    }
    private void readLatest(){
        long ticket=++generation;busy=true;controls(false,false,false);
        io.execute(()->{
            Attempt a=null;CoreFactLedger.Status st=null;boolean ok=false;boolean current=false;
            synchronized(PENDING_LOCK){
                try(var ledger=new CoreFactLedger(this)){
                    a=loadPending();
                    st=a==null?null:readState(ledger,a);
                    current=a!=null ? st!=CoreFactLedger.Status.NOT_FOUND||currentQ17(a.sessionReview(),a.planLink(),a.epoch())
                        : planContext==null || (planContext.matches(this)&&currentQ17(q17Review,planContext.factualLink(),planContext.epoch()));
                    ok=true;
                }catch(RuntimeException refused){}
            }
            var found=a;var state=st;var confirmed=ok;var accepted=current;
            runOnUiThread(()->{if(ticket==generation&&foreground&&!isFinishing())render(found,state,confirmed,accepted);});
        });
    }
    private void render(Attempt a,CoreFactLedger.Status st,boolean ok,boolean current){
        busy=false;reviewed=a;
        long revision=a==null?(planContext==null?-1:planContext.revision()):PlanFactContext.linkedRevision(a.planLink());
        planNote.setText(ok&&current&&revision>0?"Контекст черновика: ревизия "+revision+". Порция вводится отдельно.":"");
        if(!ok){controls(false,false,false);status.setText("Не удалось подтвердить состояние записи. Проверьте журнал.");return;}
        if(a==null){
            controls(current,false,false);status.setText(current?"":"Сохранённый план изменился. Запись не создана.");return;
        }
        if(st==CoreFactLedger.Status.COMMITTED){controls(false,false,true);status.setText("Запись сохранена в журнале.");}
        else if(st==CoreFactLedger.Status.NOT_FOUND){controls(false,current,!current);status.setText(current?"Факт ещё не записан. Проверьте попытку перед повтором.":"Сохранённый просмотр изменился. Эту незаписанную попытку можно снять.");}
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
                int chosen=unit.getSelectedItemPosition();
                if(chosen<1)throw new IllegalArgumentException();
                a=new Attempt(UUID.randomUUID().toString(),epoch,name.getText().toString().strip(),
                    new BigDecimal(amount.getText().toString().strip().replace(',','.')).stripTrailingZeros(),
                    chosen==1?FactCodec.Unit.G:FactCodec.Unit.ML,reviewedWall,null,planContext==null?null:planContext.factualLink(),q17Review);
            }
            a.meal();
        }catch(RuntimeException invalid){status.setText("Укажите название, положительное количество и единицу.");return;}
        var date=java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
            .withZone(java.time.ZoneId.systemDefault()).format(a.at());
        var dialog=new AlertDialog.Builder(this).setTitle("Подтвердить съеденную порцию")
            .setMessage(a.food()+" · "+a.portion().toPlainString()+" "+(a.unit()==FactCodec.Unit.G?"г":"мл")
                 +"\nВремя: "+date+"\nСостав не указан. В журнал попадёт только этот факт.")
            .setNegativeButton("Отмена",null).setPositiveButton("Записать факт",null).create();
        activeConfirmation=dialog;
        dialog.setOnDismissListener(d->{if(activeConfirmation==dialog)activeConfirmation=null;});
        dialog.show();
        var yes=dialog.getButton(AlertDialog.BUTTON_POSITIVE);yes.setFilterTouchesWhenObscured(true);
        yes.setOnTouchListener((v,e)->(e.getFlags()&(android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED
            |android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        yes.setOnClickListener(v->{
            if(reviewGeneration!=generation || activeConfirmation!=dialog || busy||!foreground||!ownerReady()
                ||!dialog.isShowing()||dialog.getWindow()==null
                ||!dialog.getWindow().getDecorView().hasWindowFocus())return;
            try{
                var now=LocalMealConfirmationClock.checked(reviewedWall,reviewedElapsed,Instant.now(),android.os.SystemClock.elapsedRealtime());
                var confirmed=prior==null?new Attempt(a.id(),a.epoch(),a.food(),a.portion(),a.unit(),a.at(),now,a.planLink(),a.sessionReview()):a;
                dialog.dismiss();submit(confirmed,prior!=null);
            }catch(IllegalArgumentException changed){dialog.dismiss();status.setText("Подтверждение устарело или время изменилось. Проверьте запись заново.");}
        });
    }
    private void submit(Attempt a,boolean retrying){
        long ticket=++generation;busy=true;controls(false,false,false);status.setText("Проверяю запись…");
        io.execute(()->{
            OwnerMealSubmission.planScoped(()->{
                    try(var ledger=new CoreFactLedger(this)){
                        var present=loadPending();
                        if(ticket==generation&&foreground&&ownerReady()&&readState(ledger,a)==CoreFactLedger.Status.NOT_FOUND
                            && currentQ17(a.sessionReview(),a.planLink(),a.epoch())
                            && (retrying?a.equals(present):(present==null
                                && (planContext==null?a.planLink()==null:planContext.factualLink().equals(a.planLink())
                                    && planContext.matches(this))
                                && store(a)))){
                            if(ticket==generation&&foreground&&ownerReady()){
                                var scope=new ConfirmedFactWriter.VerifiedScope(WorkingOwnerState.PROFILE,a.epoch(),ConfirmedFactWriter.Role.M02);
                                new ConfirmedFactWriter(ledger).confirmMeal(scope,a.ledgerRequest(),a.at(),a.confirmed(),a.meal());
                            }
                        }
                    }catch(RuntimeException refused){}
            });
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
                        if(st==CoreFactLedger.Status.COMMITTED||st==CoreFactLedger.Status.STALE_EPOCH
                            ||(st==CoreFactLedger.Status.NOT_FOUND&&a.sessionReview()!=null
                                &&!currentQ17(a.sessionReview(),a.planLink(),a.epoch())))pending.edit().clear().commit();
                    }
                }catch(RuntimeException refused){}
            }
            runOnUiThread(()->{if(ticket==generation&&foreground&&!isFinishing()){
                name.setText("");amount.setText("");unit.setSelection(0);readLatest();
            }});
        });
    }
}

/** Shared serialization for explicit owner meal submissions. Does not grant UI authority. */
final class OwnerMealSubmission {
    static final Object PENDING_LOCK=new Object();
    private OwnerMealSubmission(){}
    static void planScoped(Runnable action){
        synchronized(PENDING_LOCK){
            synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK){
                synchronized(PrivateMealPlan.FACT_CONTEXT_FENCE){action.run();}
            }
        }
    }

    enum LowOutcome { EMPTY, SAVED, UNRECORDED, STALE, UNKNOWN }
    private static android.content.SharedPreferences lowPending(android.content.Context context){
        return context.getSharedPreferences("private-low-meal-attempt",android.content.Context.MODE_PRIVATE);
    }
    private static LowOutcome lowOutcome(CoreFactLedger ledger,android.content.SharedPreferences pending){
        if(!pending.contains("request"))return LowOutcome.EMPTY;
        var request=pending.getString("request","");
        long epoch=pending.getLong("epoch",-1);
        var digest=pending.getString("digest","");
        if(!request.matches("low:[a-f0-9-]{36}")||epoch<0||!digest.matches("[a-f0-9]{64}"))
            return LowOutcome.UNKNOWN;
        var receipt=ledger.lookup(new CoreFactLedger.Scope(WorkingOwnerState.PROFILE,"M02",epoch,request));
        return switch(receipt.status()){
            case COMMITTED -> digest.equals(receipt.digest())?LowOutcome.SAVED:LowOutcome.UNKNOWN;
            case NOT_FOUND -> LowOutcome.UNRECORDED;
            case STALE_EPOCH -> LowOutcome.STALE;
            default -> LowOutcome.UNKNOWN;
        };
    }
    static LowOutcome readLow(android.content.Context context,boolean clearResolved){
        synchronized(PENDING_LOCK){
            try(var ledger=new CoreFactLedger(context)){
                var pending=lowPending(context);
                var outcome=lowOutcome(ledger,pending);
                if(clearResolved&&(outcome==LowOutcome.SAVED||outcome==LowOutcome.UNRECORDED||outcome==LowOutcome.STALE))
                    return pending.edit().clear().commit()?LowOutcome.EMPTY:LowOutcome.UNKNOWN;
                return outcome;
            }catch(RuntimeException unavailable){return LowOutcome.UNKNOWN;}
        }
    }
    static LowOutcome submitLow(android.content.Context context,long epoch,
        org.glukopapa.v4.lite.plate.ManualCatalog.Version selected,BigDecimal portion,Instant at,Instant confirmed,
        java.util.function.BooleanSupplier current){
        synchronized(PENDING_LOCK){
            synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK){
                var pending=lowPending(context);
                try(var ledger=new CoreFactLedger(context);
                    var catalog=new org.glukopapa.v4.lite.plate.PrivateManualCatalog(context,WorkingOwnerState.PROFILE)){
                    var previous=lowOutcome(ledger,pending);
                    if(previous!=LowOutcome.EMPTY)return previous;
                    var head=ledger.head(WorkingOwnerState.PROFILE);
                    if(head==null||head.epoch()!=epoch||!current.getAsBoolean())return LowOutcome.STALE;
                    // No plan or Q17 authority. Do not acquire FACT_CONTEXT_FENCE before catalogue.
                    catalog.commitWhileVisible(selected.id(),selected.revision(),()->{
                        if(!current.getAsBoolean())return false;
                        var unit=selected.product().basis()==org.glukopapa.v4.lite.plate.PortionLedger.Unit.G
                            ?FactCodec.Unit.G:FactCodec.Unit.ML;
                        var unknown=new FactCodec.Nutrients(null,null,null,null);
                        var meal=new FactCodec.Meal(List.of(new FactCodec.MealLine(selected.id(),selected.displayName(),
                            selected.declaredSource(),Long.toString(selected.revision()),unit,portion,unknown)),null);
                        var scope=new ConfirmedFactWriter.VerifiedScope(WorkingOwnerState.PROFILE,epoch,ConfirmedFactWriter.Role.M02);
                        String request="low:"+UUID.randomUUID();
                        var command=new CoreFactLedger.Command(scope.key(request),CoreFactLedger.Kind.MEAL,at,confirmed,null,
                            WorkingFactPayload.encode(new WorkingFactPayload.MealFact(meal)));
                        if(pending.edit().putString("request",request).putLong("epoch",epoch)
                            .putString("digest",CoreFactLedger.digest(command)).commit()&&current.getAsBoolean())
                            new ConfirmedFactWriter(ledger).confirmMeal(scope,request,at,confirmed,meal);
                        return true;
                    });
                }catch(RuntimeException refused){}
                // A catalogue exception cannot roll back CORE; never infer failure from it.
                var readBack=readLow(context,false);
                return readBack==LowOutcome.EMPTY?LowOutcome.STALE:readBack;
            }
        }
    }
}
