package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Unexported in a disposable native UI trial; never shipped with the ordinary CORE. */
public class WorkingV2DetailActivity extends Activity {
    static final String TRIAL="org.glukopapa.v4.lite.core.ledgerprobe", PROFILE="local-owner";
    private static final String OPEN_EXACT="org.glukopapa.v4.lite.OPEN_EXACT_CORRECTION";
    private static final String OPEN_LINKED="org.glukopapa.v4.lite.OPEN_M01_CORRECTION";
    private boolean fromJournal;
    private record Target(String id, long epoch, long revision, long sequence) {
        boolean matches(WorkingCorrectionProjection.Scope scope) {
            return scope!=null && epoch==scope.epoch() && revision==scope.factRevision() && sequence==scope.correctionSequence();
        }
    }
    private Target target;
    private boolean exactCompleted;
    private Journal store;
    private WorkingCorrectionPreview previews;
    private WorkingCorrectionWriter writes;
    private WorkingCorrectionProjection views;
    private WorkingCorrectionProjection.Scope scope;
    private WorkingCorrectionProjection.View selected;
    private AlertDialog active;
    private android.widget.Spinner picker;
    private java.util.List<String> choices=List.of();
    private String selectedId,mealSelectionFact,selectedMealRow;
    private Button chooseMealRow, voidMeal;
    TextView details, outcome;
    EditText amount;
    Button review;

    static Intent exactIntent(Context context, Class<? extends WorkingV2DetailActivity> component,
                              String id, CoreFactLedger.Head head, long sequence) {
        return new Intent(context,component).setAction(OPEN_EXACT).putExtra("fact",id)
            .putExtra("epoch",head.epoch()).putExtra("revision",head.revision()).putExtra("sequence",sequence);
    }

    static Intent linkedIntent(Context context,Class<? extends WorkingV2DetailActivity> component,
                               String id,CoreFactLedger.Head head,long sequence) {
        return exactIntent(context,component,id,head,sequence).setAction(OPEN_LINKED);
    }

    static boolean canOpenExact(CoreFactLedger ledger, java.util.function.Supplier<String> owner,
                                String id, CoreFactLedger.Head head, long sequence) {
        var db=ledger.getReadableDatabase();
        var projection=new WorkingCorrectionProjection(db,owner);
        var scope=projection.open(PROFILE);
        return new Target(id,head.epoch(),head.revision(),sequence).matches(scope)
            && eligibleExact(db,projection.read(scope,id),true);
    }

    private static boolean eligibleExact(SQLiteDatabase db, WorkingCorrectionProjection.View view, boolean allowVoid) {
        if(view.status()!=WorkingCorrectionProjection.Status.ORIGINAL || view.original()==null)return false;
        if(view.original().payload() instanceof WorkingFactPayload.InjectionFact)return true;
        if(!(view.original().payload() instanceof WorkingFactPayload.MealFact meal))return false;
        return WorkingCorrectionPreview.editableManualMeal(meal.meal()) || allowVoid
            && meal.meal().items().size()==1 && !hasLinkedInjection(db,view.original().factId());
    }

    private static boolean hasLinkedInjection(SQLiteDatabase db,String id) {
        try(var q=db.rawQuery("SELECT 1 FROM core_fact WHERE profile_id=? AND meal_fact_id=? LIMIT 1",new String[]{PROFILE,id})){
            return q.moveToFirst();
        }catch(RuntimeException unavailable){return true;}
    }

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!allowedPackage() || !runtimeAllowed()){finish();return;}
        var intent=getIntent();
        fromJournal=OPEN_LINKED.equals(intent.getAction());
        if(fromJournal || OPEN_EXACT.equals(intent.getAction())){
            try {
                var id=intent.getStringExtra("fact");
                long epoch=intent.getLongExtra("epoch",-1), revision=intent.getLongExtra("revision",-1),
                    sequence=intent.getLongExtra("sequence",-1);
                if(!mealVoidEnabled() || id==null || !id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                    || epoch<0 || revision<1 || sequence<0){finish();return;}
                if(fromJournal && (state!=null || !initializeLinkedEdit(intent,id))){
                    finish();return;
                }
                target=new Target(id,epoch,revision,sequence);
            }catch(RuntimeException invalid){finish();return;}
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=new TextView(this);title.setText("Поправка подтверждённой записи");box.addView(title);
        picker=new android.widget.Spinner(this);
        picker.setContentDescription("Выбрать запись для поправки");picker.setSaveEnabled(false);
        picker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> a,android.view.View v,int index,long id){
                if(index>=0 && index<choices.size()){
                    String next=choices.get(index);
                    if(!java.util.Objects.equals(selectedId,next)&&amount!=null)amount.getText().clear();
                    selectedId=next;showRecord();
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> a){}
        });
        box.addView(picker);
        if(target!=null)picker.setVisibility(android.view.View.GONE);
        chooseMealRow=new Button(this);chooseMealRow.setText("Выбрать строку еды");
        chooseMealRow.setFilterTouchesWhenObscured(true);
        chooseMealRow.setVisibility(android.view.View.GONE);
        chooseMealRow.setOnClickListener(v->selectMealRow());box.addView(chooseMealRow);
        details=new TextView(this);box.addView(details);
        amount=new EditText(this);amount.setHint("Уточнённая порция");
        amount.setContentDescription("Уточнённая порция");amount.setSaveEnabled(false);
        amount.setSingleLine();amount.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});box.addView(amount);
        review=new Button(this);review.setText("Проверить поправку");review.setEnabled(false);
        review.setFilterTouchesWhenObscured(true);review.setOnClickListener(v->prepare());box.addView(review);
        voidMeal=new Button(this);voidMeal.setText("Аннулировать запись еды");
        voidMeal.setVisibility(android.view.View.GONE);
        voidMeal.setFilterTouchesWhenObscured(true);
        voidMeal.setOnClickListener(v->prepareVoidMeal());box.addView(voidMeal);
        outcome=new TextView(this);box.addView(outcome);
        setContentView(box);box.requestApplyInsets();
        try {
            store=new Journal(this);
            var d=store.getWritableDatabase();
            views=new WorkingCorrectionProjection(d,this::allowedProfile);
            previews=new WorkingCorrectionPreview(store::getWritableDatabase,this::allowedProfile,SystemClock::elapsedRealtime);
            writes=new WorkingCorrectionWriter(store::getWritableDatabase,previews);
        }catch(RuntimeException unavailable){outcome.setText("Журнал недоступен.");}
    }

    @Override protected void onResume(){super.onResume();render();}
    @Override protected void onPause(){
        if(active!=null){active.dismiss();active=null;}
        if(amount!=null)amount.getText().clear();
        if(details!=null)details.setText("");
        mealSelectionFact=null;selectedMealRow=null;
        choices=List.of();if(picker!=null)picker.setAdapter(null);
        super.onPause();
    }
    @Override protected void onDestroy(){if(store!=null)store.close();super.onDestroy();}

    protected boolean runtimeAllowed(){
        return "ranchu".equals(android.os.Build.HARDWARE) && android.os.Build.VERSION.SDK_INT==36;
    }
    protected boolean allowedPackage(){return TRIAL.equals(getPackageName());}
    protected boolean mealVoidEnabled(){return false;}
    protected boolean activeOwner(){return true;} // isolated fixture; real module trial verifies stored owner readiness
    protected boolean initializeLinkedEdit(Intent intent,String id){return false;}
    protected boolean linkedEditAllowed(){return false;}
    private String allowedProfile() {
        if(isFinishing() || isDestroyed() || store==null || !activeOwner()
            || (fromJournal && !linkedEditAllowed()))return null;
        try(var q=store.getReadableDatabase().rawQuery("SELECT profile_id FROM core_profile LIMIT 2",null)){
            return q.moveToFirst() && PROFILE.equals(q.getString(0)) && !q.moveToNext()?PROFILE:null;
        }catch(RuntimeException unavailable){return null;}
    }

    private void render() {
        if(views==null || details==null)return;
        review.setEnabled(false);amount.setEnabled(false);selected=null;
        chooseMealRow.setVisibility(android.view.View.GONE);
        voidMeal.setVisibility(android.view.View.GONE);
        scope=views.open(PROFILE);
        if(target!=null){
            if(exactCompleted){
                choices=List.of();selectedId=null;
                details.setText("Вернитесь в журнал, чтобы увидеть изменения.");return;
            }
            if(!target.matches(scope)){
                choices=List.of();selectedId=null;
                details.setText("Журнал изменился. Откройте запись заново.");return;
            }
            selectedId=target.id();choices=List.of(selectedId);showRecord();return;
        }
        if(scope==null){choices=List.of();picker.setAdapter(null);details.setText("Локальный журнал недоступен.");return;}
        var ids=new java.util.ArrayList<String>();var labels=new java.util.ArrayList<String>();
        try(var q=store.getReadableDatabase().rawQuery("SELECT fact_id,kind,revision FROM core_fact WHERE profile_id=? ORDER BY revision DESC LIMIT 24",new String[]{PROFILE})){
            while(q.moveToNext()){
                ids.add(q.getString(0));
                labels.add(("MEAL".equals(q.getString(1))?"Еда":"Инъекция")+" · №"+q.getLong(2));
            }
        }
        choices=List.copyOf(ids);
        if(choices.isEmpty()){picker.setAdapter(null);details.setText("Записей нет.");return;}
        int idx=selectedId==null?-1:choices.indexOf(selectedId);
        if(idx<0)idx=0;
        selectedId=choices.get(idx);
        var adapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        picker.setAdapter(adapter);picker.setSelection(idx,false);
        showRecord();
    }

    private void showRecord() {
        review.setEnabled(false);amount.setEnabled(false);selected=null;
        chooseMealRow.setVisibility(android.view.View.GONE);
        voidMeal.setVisibility(android.view.View.GONE);
        if(!java.util.Objects.equals(selectedId,mealSelectionFact)){
            selectedMealRow=null;mealSelectionFact=selectedId;
        }
        if(scope==null || selectedId==null || !choices.contains(selectedId)) return;
        selected=views.read(scope,selectedId);
        if(target!=null && !eligibleExact(store.getReadableDatabase(),selected,mealVoidEnabled())){
            selected=null;details.setText("Запись недоступна для поправки.");return;
        }
        if(selected.original()!=null && selected.original().payload() instanceof WorkingFactPayload.InjectionFact first){
            showInjection(first.injection());return;
        }
        amount.setHint("Уточнённая порция");amount.setContentDescription("Уточнённая порция");
        amount.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
        if(selected.original()==null || !(selected.original().payload() instanceof WorkingFactPayload.MealFact first)){
            details.setText("Подтверждённая порция недоступна.");return;
        }
        var items=first.meal().items();
        if(mealVoidEnabled() && selected.status()==WorkingCorrectionProjection.Status.ORIGINAL && items.size()==1
            && (target==null || !hasLinkedInjection(store.getReadableDatabase(),selectedId)))
            voidMeal.setVisibility(android.view.View.VISIBLE);
        boolean eligible=WorkingCorrectionPreview.editableManualMeal(first.meal());
        if(items.size()==1)selectedMealRow=items.get(0).rowId();
        else if(eligible)chooseMealRow.setVisibility(android.view.View.VISIBLE);
        else {details.setText("Поправка этого состава недоступна. Исходная запись сохранена.");return;}

        int index=mealRowIndex(items,selectedMealRow);
        if(index<0){details.setText("Выберите строку еды для просмотра или поправки.");return;}
        var original=items.get(index);
        String state=(items.size()==1?"":mealRowLabel(index,original)+"\n")+"Исходная порция: "+text(original);
        if(selected.status()==WorkingCorrectionProjection.Status.AMENDED
             && selected.effective().payload() instanceof WorkingFactPayload.MealFact corrected) {
            int effective=mealRowIndex(corrected.meal().items(),original.rowId());
            if(effective>=0) {
                var resolved=corrected.meal().items().get(effective);
                state+=items.size()>1 && original.portion().compareTo(resolved.portion())==0
                    ?"\nПорция не менялась.":"\nИсправленная порция: "+text(resolved);
            }
        } else if(selected.status()==WorkingCorrectionProjection.Status.VOIDED)state+="\nЗапись отменена; оригинал сохранён.";
        boolean rowEditable=WorkingCorrectionPreview.editableManualRow(original);
        if(eligible && !rowEditable)state+="\nПорция из каталога не редактируется.";
        details.setText(state);
        boolean editable=selected.status()==WorkingCorrectionProjection.Status.ORIGINAL && eligible && rowEditable;
        review.setEnabled(editable);amount.setEnabled(editable);
    }

    private static int mealRowIndex(List<FactCodec.MealLine> rows,String rowId) {
        if(rowId!=null)for(int i=0;i<rows.size();i++)if(rowId.equals(rows.get(i).rowId()))return i;
        return -1;
    }

    private static String mealRowLabel(int index,FactCodec.MealLine row) {
        return "Строка "+(index+1)+": "+row.productId();
    }

    private void selectMealRow() {
        if(active!=null || selected==null || selected.original()==null || scope==null
            || !(selected.original().payload() instanceof WorkingFactPayload.MealFact meal)
            || !WorkingCorrectionPreview.editableManualMeal(meal.meal()))return;
        final String expected=selected.original().factId();
        var rows=meal.meal().items();
        if(rows.size()<2)return;
        var labels=new String[rows.size()];
        for(int i=0;i<rows.size();i++)labels[i]=mealRowLabel(i,rows.get(i))+" · "+text(rows.get(i));
        var dialog=new AlertDialog.Builder(this).setTitle("Выбрать строку еды")
            .setItems(labels,(menu,index)->{
                if(index>=0 && index<rows.size() && expected.equals(selectedId)){
                    selectedMealRow=rows.get(index).rowId();amount.getText().clear();outcome.setText("");
                    showRecord();
                }
            }).setNegativeButton("Отмена",null).create();
        active=dialog;
        dialog.setOnDismissListener(d->{if(active==dialog)active=null;});
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private void showInjection(FactCodec.Injection original) {
        amount.setHint("Уточнённое записанное количество");
        amount.setContentDescription("Уточнённое записанное количество");
        // Keep the literal input so a rejected character cannot turn it into an accepted prefix.
        amount.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        amount.setFilters(new InputFilter[0]);
        String state="Исходное записанное количество: "+text(original);
        if(selected.status()==WorkingCorrectionProjection.Status.AMENDED){
            if(selected.effective()==null
                    || !(selected.effective().payload() instanceof WorkingFactPayload.InjectionFact corrected)
                    || !sameInjectionIdentity(original,corrected.injection())
                    || !selected.original().when().equals(selected.effective().when())){
                details.setText("Исправление записи не подтверждено.");return;
            }
            state+="\nИсправленное записанное количество: "+text(corrected.injection());
        }else if(selected.status()==WorkingCorrectionProjection.Status.VOIDED){
            state+="\nЗапись отменена; оригинал сохранён.";
        }
        state+="\nКласс: "+original.insulinClass().name()+" · Время: "+selected.original().when()
            +" · "+(original.mealFactId()==null?"Без связи с едой":"Связь с едой сохранена");
        details.setText(state);
        boolean editable=selected.status()==WorkingCorrectionProjection.Status.ORIGINAL;
        review.setEnabled(editable);amount.setEnabled(editable);
    }

    private static boolean sameInjectionIdentity(FactCodec.Injection a,FactCodec.Injection b){
        return a.medicationId().equals(b.medicationId()) && a.insulinClass()==b.insulinClass()
            && java.util.Objects.equals(a.mealFactId(),b.mealFactId());
    }

    private static String text(FactCodec.Injection row){return row.recordedUnits().toPlainString()+" ЕД";}

    private static String text(FactCodec.MealLine row){return row.portion().toPlainString()+" "+(row.unit()==FactCodec.Unit.G?"г":"мл");}

    private void prepare() {
        if(!review.isEnabled() || active!=null || selected==null || scope==null)return;
        var again=views.read(scope,selected.original().factId());
        if(again.status()!=WorkingCorrectionProjection.Status.ORIGINAL){render();return;}
        if(again.original().payload() instanceof WorkingFactPayload.InjectionFact shot){prepareInjection(again,shot.injection());return;}
        if(!(again.original().payload() instanceof WorkingFactPayload.MealFact source)
            || !WorkingCorrectionPreview.editableManualMeal(source.meal())){render();return;}
        var rows=source.meal().items();
        int index=mealRowIndex(rows,selectedMealRow);
        if(index<0){render();return;}
        var original=rows.get(index);
        if(!WorkingCorrectionPreview.editableManualRow(original)){render();return;}
        WorkingCorrectionPreview.Preparation prepared;
        FactCodec.MealLine updated;
        try{
            String raw=amount.getText().toString().trim().replace(',','.');
            if(!raw.matches("[0-9]{1,8}(\\.[0-9]{1,4})?"))throw new IllegalArgumentException();
            var value=new BigDecimal(raw);
            if(value.compareTo(original.portion())==0)throw new IllegalArgumentException();
            updated=new FactCodec.MealLine(original.rowId(),original.productId(),original.source(),original.version(),
                original.unit(),value,original.nutrients());
            var revised=new java.util.ArrayList<>(rows);
            revised.set(index,updated);
            var request=new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,
                UUID.randomUUID().toString(),scope.epoch()),again.original().factId(),CorrectionCodec.Actor.M02,
                FactIntent.Kind.MEAL,1,CorrectionCodec.State.CONFIRMED,Instant.now(),again.original().when(),
                new CorrectionCodec.Meal(new FactCodec.Meal(revised,null)));
            prepared=prepareTicket(request);
        }catch(IllegalArgumentException invalid){outcome.setText("Введите другую записанную порцию.");return;}
        String row=rows.size()==1?"":mealRowLabel(index,original)+". ";
        showConfirmation(prepared,row+"Было: "+text(original)+". Станет: "+text(updated)+". Исходная запись останется в истории.");
    }

    private void prepareVoidMeal() {
        if(!mealVoidEnabled() || active!=null || selected==null || selected.original()==null || scope==null)return;
        var current=views.read(scope,selected.original().factId());
        if(current.status()!=WorkingCorrectionProjection.Status.ORIGINAL
            || !(current.original().payload() instanceof WorkingFactPayload.MealFact original)
            || original.meal().items().size()!=1){render();return;}
        var id=current.original().factId();
        try(var q=store.getReadableDatabase().rawQuery(
            "SELECT 1 FROM core_fact WHERE profile_id=? AND meal_fact_id=? LIMIT 1",new String[]{PROFILE,id})){
            if(q.moveToFirst()){outcome.setText("Нельзя аннулировать запись еды, связанную с инъекцией.");return;}
        }catch(RuntimeException unavailable){outcome.setText("Запись недоступна.");return;}
        var request=new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,
            UUID.randomUUID().toString(),scope.epoch()),id,CorrectionCodec.Actor.M02,
            FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,Instant.now(),null,null);
        var line=original.meal().items().get(0);
        showConfirmation(prepareTicket(request),mealRowLabel(0,line)+" · "+text(line)+" · "+current.original().when()
            +"\n\nЗапись исчезнет из активного журнала. Исходная запись останется в истории.",true);
    }

    private void prepareInjection(WorkingCorrectionProjection.View current,FactCodec.Injection original){
        try{
            String raw=amount.getText().toString().trim().replace(',','.');
            if(raw.length()>16 || !raw.matches("[0-9]{1,8}(\\.[0-9]{1,4})?"))
                throw new IllegalArgumentException();
            var value=new BigDecimal(raw);
            if(value.compareTo(original.recordedUnits())==0)throw new IllegalArgumentException();
            var corrected=new FactCodec.Injection(original.medicationId(),original.insulinClass(),value,original.mealFactId());
            var request=new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,
                UUID.randomUUID().toString(),scope.epoch()),current.original().factId(),CorrectionCodec.Actor.M03,
                FactIntent.Kind.INJECTION,1,CorrectionCodec.State.CONFIRMED,Instant.now(),current.original().when(),
                new CorrectionCodec.Injection(corrected));
            var prepared=prepareTicket(request);
            showConfirmation(prepared,"Записано: "+text(original)+". Поправка записи: "+text(corrected)
                +". Исходная запись останется в истории.");
        }catch(IllegalArgumentException invalid){outcome.setText("Введите другое записанное количество.");}
    }

    private WorkingCorrectionPreview.Preparation prepareTicket(CorrectionCodec.Request request) {
        return target==null?previews.prepare(request):previews.prepare(request,
            new CoreFactLedger.Head(target.epoch(),target.revision()),target.sequence());
    }

    private void showConfirmation(WorkingCorrectionPreview.Preparation prepared,String message) {
        showConfirmation(prepared,message,false);
    }

    private void showConfirmation(WorkingCorrectionPreview.Preparation prepared,String message,boolean voiding) {
        if(prepared.ticket()==null){outcome.setText("Предпросмотр устарел.");render();return;}
        var dialog=new AlertDialog.Builder(this).setTitle(voiding?"Аннулировать запись еды?":"Подтвердить исправление записи")
            .setMessage(message)
            .setNegativeButton("Отмена",(d,w)->{
                amount.getText().clear();outcome.setText(voiding?"Запись не изменена.":"Поправка отменена.");
            })
            .setPositiveButton(voiding?"Аннулировать":"Сохранить поправку",null).create();
        active=dialog;
        dialog.setOnDismissListener(d->{prepared.ticket().close();active=null;});
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        var commit=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        commit.setFilterTouchesWhenObscured(true);
        commit.setOnTouchListener((v,e)->(e.getFlags()&(MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        commit.setOnClickListener(v->{
            if(active!=dialog || !dialog.isShowing() || isFinishing() || isDestroyed())return;
            commit.setEnabled(false);
            var result=writes.confirmed(prepared.ticket());
            boolean saved=result.code()==WorkingCorrectionWriter.Code.SAVED;
            if(target!=null && saved)exactCompleted=true;
            dialog.dismiss();amount.getText().clear();render();
            outcome.setText(voiding?(saved?"Запись еды аннулирована.":"Запись не аннулирована.")
                :(saved?"Поправка сохранена.":"Поправка не подтверждена."));
        });
    }

    static final class Journal extends SQLiteOpenHelper {
        private final Context context;
        Journal(Context c){super(c.getApplicationContext(),CoreFactLedger.DB,null,2);context=c.getApplicationContext();}
        @Override public void onConfigure(SQLiteDatabase d){d.setForeignKeyConstraintsEnabled(true);}
        @Override public void onCreate(SQLiteDatabase d){throw new IllegalStateException("No existing trial journal");}
        @Override public void onUpgrade(SQLiteDatabase db,int from,int to){
            if(from!=1 || to!=2 || !CoreFactLedger.allowAuxiliaryV1Upgrade())throw new IllegalStateException("Migration not approved");
            try(var sql=context.getAssets().open(WorkingCorrectionMigration.ASSET)){WorkingCorrectionMigration.apply(db,sql);}
            catch(IOException e){throw new IllegalStateException("Migration unavailable",e);}
        }
    }
}
