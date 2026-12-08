package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;

public abstract class WorkEntryActivity extends Activity {
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private PrivateFactDraftFile drafts;
    private EditText name,amount;
    private Spinner unit;
    private TextView status,timeLabel,savedAttempt;
    private Button send,check,forget,coreHome;
    private ScrollView scroll;
    private LinearLayout attemptHeader,attemptActions,formFooter;
    private boolean attemptLayout;
    private boolean resumed,openingCore;
    private Instant at;
    private final BroadcastReceiver timeZoneReceiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(timeVisible && Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())){
                renderTime();
                showSavedAttempt();
            }
        }
    };
    private AlertDialog timePicker;
    private boolean timeVisible;
    private Draft pending;
    private ReceiptState pendingReceipt;
    private boolean available,busy,boundTrial;
    protected abstract Kind kind();
    protected abstract String corePin();
    protected void addModuleControls(LinearLayout container) {}
    protected void moduleBusyChanged() {}
    protected boolean sourceSelected() { return false; }
    protected FactCodec.Meal preparedMeal() {return null;}
    protected String injectionMealId(){return null;}
    protected final boolean hasEnteredFactFields(boolean includeNameAndUnit) {
        return at!=null || !amount.getText().toString().isBlank()
            || (includeNameAndUnit && (!name.getText().toString().isBlank() || enteredUnit()>0));
    }
    protected final void clearEnteredAmount(){amount.setText("");}
    protected final void resetEnteredTime(){at=null;timeLabel.setText("Укажите время факта.");}
    protected void clearSource() {}
    protected FactCodec.Meal mealFrom(String name,BigDecimal quantity,int picked) {
        var item=new FactCodec.MealLine("manual-row",name,"manual","v1",picked==1?FactCodec.Unit.G:FactCodec.Unit.ML,
            quantity,new FactCodec.Nutrients(null,null,null,null));
        return new FactCodec.Meal(java.util.List.of(item),null);
    }
    protected final boolean inputUnlocked() { return available && !busy && pending==null && !finishing(); }
    protected final void setModuleMessage(String msg) { status.setText(msg); }
    protected final void replaceNameAndUnit(String label,int selection) {
        name.setText(label);unit.setSelection(selection);updateButtons();
    }
    protected final boolean prepareManualEntry(String label,int selection) {
        if(!inputUnlocked() || label==null || label.isBlank() || label.length()>120
            || label.codePoints().anyMatch(ch->Character.isISOControl(ch)||Character.getType(ch)==Character.FORMAT)
            || selection<1 || selection>2)return false;
        clearSource();
        clearEnteredAmount();resetEnteredTime();
        replaceNameAndUnit(label.strip(),selection);
        return true;
    }
    @Override public final void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        drafts=new PrivateFactDraftFile(this);
        boundTrial=EntryAttemptPort.boundEnabled(this);
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=new TextView(this);title.setTextSize(22);
        title.setText(kind()==Kind.MEAL?"Записать съеденное":"Записать уже сделанную инъекцию");root.addView(title);
        // Keep recovery controls ahead of the disabled form, without shrinking touch targets.
        attemptHeader=new LinearLayout(this);attemptHeader.setOrientation(LinearLayout.VERTICAL);root.addView(attemptHeader);
        attemptActions=new LinearLayout(this);attemptActions.setOrientation(LinearLayout.VERTICAL);attemptHeader.addView(attemptActions);
        attemptActions.setVisibility(View.GONE);
        name=new EditText(this);name.setSingleLine(true);name.setSaveEnabled(false);name.setContentDescription("Поле названия");
        name.setHint(kind()==Kind.MEAL?"Название продукта":"Название инсулина");root.addView(name);
        amount=new EditText(this);amount.setSingleLine(true);amount.setSaveEnabled(false);amount.setContentDescription("Поле количества");
        ExactDecimalField.configure(amount);
        amount.setHint(kind()==Kind.MEAL?"Съеденное количество":"Фактически введено, ед.");root.addView(amount);
        unit=new Spinner(this);unit.setSaveEnabled(false);unit.setContentDescription("Выбор единицы или типа");
        var values=kind()==Kind.MEAL?new String[]{"Выберите единицу","Граммы","Миллилитры"}:
            new String[]{"Выберите тип","Быстрый","Базальный"};
        var adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);unit.setAdapter(adapter);root.addView(unit);
        addModuleControls(root);
        timeLabel=new TextView(this);timeLabel.setText("Укажите время факта.");root.addView(timeLabel);
        button(root,"Сейчас",()->setTime(Instant.now()));
        button(root,"Другое время",this::chooseTime);
        formFooter=new LinearLayout(this);formFooter.setOrientation(LinearLayout.VERTICAL);root.addView(formFooter);
        status=new TextView(this);formFooter.addView(status);
        send=button(formFooter,"Отправить на подтверждение",this::submit);
        coreHome=button(attemptActions,"Открыть CORE",this::openCore);
        coreHome.setFilterTouchesWhenObscured(true);
        check=button(attemptActions,"Проверить квитанцию",this::lookup);
        forget=button(attemptActions,"Закрыть попытку",this::forget);
        savedAttempt=new TextView(this);savedAttempt.setSaveEnabled(false);
        savedAttempt.setContentDescription("Сохранённая попытка");savedAttempt.setVisibility(View.GONE);attemptActions.addView(savedAttempt);
        scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);root.requestApplyInsets();
        updateButtons();
        executor.execute(()->{
            try {
                var saved=drafts.readSaved();var stored=saved==null?null:saved.draft();
                var retired=saved!=null&&saved.retired();
                runOnUiThread(()->{ if(finishing())return;pending=stored;pendingReceipt=retired?ReceiptState.RESTART:null;available=true;
                    status.setText(retired?STALE_ATTEMPT:stored==null?"Подтверждение проходит в CORE.":
                        proofNeedsBoundPort(stored)?"Защищённая попытка требует совместимого модуля. Проверьте журнал.":
                        legacyReadOnly(stored)?"Старая попытка: доступна только проверка квитанции.":
                        kind()==Kind.INJECTION?"Есть незакрытая попытка. Сначала проверьте квитанцию CORE.":
                        "Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.");
                    updateButtons(); });
            } catch(Exception e) {
                runOnUiThread(()->{ if(finishing())return;status.setText("Не удалось проверить сохранённую попытку. Новая запись заблокирована."); });
            }
        });
    }
    private Button button(LinearLayout parent,String label,Runnable fn) {
        var b=new Button(this);b.setText(label);b.setOnClickListener(v->fn.run());parent.addView(b);return b;
    }
    private boolean finishing() { return isFinishing() || isDestroyed(); }
    private boolean legacyReadOnly(Draft draft) {return boundTrial && draft!=null && draft.proof()==null;}
    private boolean proofNeedsBoundPort(Draft draft){return !boundTrial && draft!=null && draft.proof()!=null;}
    private boolean injectionPending() { return kind()==Kind.INJECTION && pending!=null; }
    private static final String STALE_ATTEMPT="Попытка больше не действует. Сверьте журнал. Не повторяйте действие.";
    private boolean retryAllowed() { return pendingReceipt!=ReceiptState.RESTART && pendingReceipt!=ReceiptState.RECEIPT_FOUND && (!injectionPending() || pendingReceipt==ReceiptState.NOT_CONFIRMED); }
    private void updateButtons() {
        boolean old=legacyReadOnly(pending), protectedOffline=proofNeedsBoundPort(pending);
        send.setEnabled(available && !busy && !old && !protectedOffline && retryAllowed());check.setEnabled(available && !busy && pending!=null && !protectedOffline);
        forget.setEnabled(available && !busy && pending!=null);
        send.setText(pending==null?"Отправить на подтверждение":
            pendingReceipt==ReceiptState.RECEIPT_FOUND?"Запись подтверждена":
            pendingReceipt==ReceiptState.RESTART?"Попытка недействительна":protectedOffline?"Нужен совместимый модуль":old?"Старый запрос нельзя повторить":
            !retryAllowed()?"Сначала проверьте квитанцию":"Повторить тот же запрос");
        name.setEnabled(pending==null && !busy && !sourceSelected());
        amount.setEnabled(pending==null && !busy && preparedMeal()==null);
        unit.setEnabled(pending==null && !busy && !sourceSelected());
        updateCoreHome();
        showSavedAttempt();
        moduleBusyChanged();
        layoutAttempt(pending!=null);
    }
    private void layoutAttempt(boolean locked) {
        if(attemptLayout==locked)return;
        attemptLayout=locked;
        if(locked){
            move(status,attemptHeader,0);
            move(send,attemptActions,3);
            attemptActions.setVisibility(View.VISIBLE);
            var ime=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(ime!=null)ime.hideSoftInputFromWindow(scroll.getWindowToken(),0);
        }else{
            move(send,formFooter,formFooter.getChildCount());
            attemptActions.setVisibility(View.GONE);
            // Keep the close result visible above the fresh form. The next submit returns it to the form footer.
        }
        scroll.post(()->{if(!finishing() && attemptLayout==locked)scroll.scrollTo(0,0);});
    }

    private static void move(View control,LinearLayout destination,int index) {
        ((LinearLayout)control.getParent()).removeView(control);
        destination.addView(control,index);
    }

    private boolean coreHomeAvailable() {
        return available && pending!=null && !legacyReadOnly(pending) && !proofNeedsBoundPort(pending) && pendingReceipt!=ReceiptState.RECEIPT_FOUND && pendingReceipt!=ReceiptState.RESTART;
    }
    private void updateCoreHome() {
        coreHome.setVisibility(coreHomeAvailable()?View.VISIBLE:View.GONE);
        coreHome.setEnabled(coreHomeAvailable() && resumed && !busy && !openingCore && !finishing());
    }
    private void openCore() {
        if(!coreHomeAvailable() || !resumed || busy || openingCore || finishing() || !hasWindowFocus())return;
        openingCore=true;updateCoreHome();
        boolean opened;
        try {opened=WorkingFactProposalClient.openCoreHome(this,endpoint("offer"));}
        catch(IllegalArgumentException invalid) {opened=false;}
        if(!opened){
            openingCore=false;updateCoreHome();
            status.setText("Не удалось открыть проверенный CORE. Попытка не изменена.");
        }
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;openingCore=false;updateCoreHome();
    }
    @Override protected void onPause(){
        resumed=false;updateCoreHome();super.onPause();
    }

    private void showSavedAttempt() {
        var draft=pending;
        if(draft==null){savedAttempt.setText("");savedAttempt.setVisibility(View.GONE);return;}
        var summary=new StringBuilder("Сохранённая попытка\nЭто локальная попытка. Подтверждение проверяйте по квитанции CORE.\nВремя факта: ");
        summary.append(draft.occurred().atZone(ZoneId.systemDefault()).toOffsetDateTime());
        var payload=WorkingFactPayload.decode(draft.canonicalCopy());
        if(payload instanceof WorkingFactPayload.InjectionFact record){
            var shot=record.injection();
            summary.append("\nПрепарат: ").append(shot.medicationId())
                .append("\nТип: ").append(shot.insulinClass()==FactCodec.InsulinClass.RAPID?"быстрый":"базальный")
                .append("\nЗаписанное количество: ").append(shownQuantity(shot.recordedUnits())).append(" ЕД");
        } else if(payload instanceof WorkingFactPayload.MealFact record){
            var items=record.meal().items();
            summary.append("\nПозиций в записи: ").append(items.size());
            int shown=Math.min(3,items.size());
            for(int i=0;i<shown;i++){
                var row=items.get(i);
                summary.append("\n").append(row.productId()).append(" · ").append(shownQuantity(row.portion()))
                    .append(row.unit()==FactCodec.Unit.G?" г":" мл");
            }
            if(items.size()>shown)summary.append("\nОстальных позиций: ").append(items.size()-shown);
        }
        savedAttempt.setText(summary);savedAttempt.setVisibility(View.VISIBLE);
    }
    private static String shownQuantity(BigDecimal number) {return number.toPlainString().replace('.',',');}

    private void setTime(Instant when) {
        if(pending!=null || busy) return;
        at=when;renderTime();
    }
    private void renderTime(){
        timeLabel.setText(at==null?"Укажите время факта.":
            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                .format(at.atZone(ZoneId.systemDefault())));
    }
    private void chooseTime() {
        if(!timeVisible || !inputUnlocked() || timePicker!=null)return;
        var zone=ZoneId.systemDefault();
        var now=LocalDateTime.now(zone);
        var date=new DatePickerDialog(this,(view,y,m,d)->{
            if(!timeVisible || !inputUnlocked())return;
            var clock=new TimePickerDialog(this,(v,h,min)->{
                if(!timeVisible || !inputUnlocked())return;
                var choice=FactLocalTime.select(LocalDateTime.of(y,m+1,d,h,min),zone,ZoneId.systemDefault(),Instant.now());
                if(choice.state()==FactLocalTime.State.ACCEPTED){setTime(choice.instant());return;}
                resetEnteredTime();
                status.setText(switch(choice.state()){
                    case ZONE_CHANGED -> "Часовой пояс изменился. Укажите время заново.";
                    case AMBIGUOUS -> "Неоднозначное местное время. Укажите другое время.";
                    case FUTURE -> "Время факта не может быть будущим.";
                    default -> throw new AssertionError();
                });
            },now.getHour(),now.getMinute(),true);
            showTimePicker(clock);
        },now.getYear(),now.getMonthValue()-1,now.getDayOfMonth());
        date.getDatePicker().setMaxDate(now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()-1);
        showTimePicker(date);
    }
    private void showTimePicker(AlertDialog dialog) {
        timePicker=dialog;
        dialog.setButton(AlertDialog.BUTTON_NEGATIVE,"Отмена",(d,w)->d.cancel());
        dialog.setOnDismissListener(d->{if(timePicker==dialog)timePicker=null;});
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    @Override protected void onStart(){
        super.onStart();timeVisible=true;
        registerReceiver(timeZoneReceiver,new IntentFilter(Intent.ACTION_TIMEZONE_CHANGED),Context.RECEIVER_NOT_EXPORTED);
        renderTime();
        showSavedAttempt();
    }
    @Override protected void onStop(){
        timeVisible=false;
        unregisterReceiver(timeZoneReceiver);
        if(timePicker!=null){var dialog=timePicker;timePicker=null;dialog.dismiss();}
        super.onStop();
    }
    protected final int enteredUnit(){return unit.getSelectedItemPosition();}
    protected final String enteredLabel(){return name.getText().toString();}
    protected final String enteredAmountText(){return amount.getText().toString();}
    protected final BigDecimal enteredQuantity(){
        String number=amount.getText().toString().trim().replace(',','.');
        if(!number.matches("[0-9]{1,7}(\\.[0-9]{1,4})?"))throw new IllegalArgumentException("Invalid quantity");
        return new BigDecimal(number);
    }
    private Draft fromFields() {
        if(at==null || at.isAfter(Instant.now()))throw new IllegalArgumentException("Missing fact time");
        var plate=kind()==Kind.MEAL?preparedMeal():null;
        if(plate!=null)return meal("local-owner",at,plate);
        String n=name.getText().toString().trim();
        int picked=enteredUnit();
        if(n.isBlank() || n.length()>(kind()==Kind.MEAL?120:100) || picked<1)
            throw new IllegalArgumentException("Missing fields");
        var value=enteredQuantity();
        if(kind()==Kind.MEAL) return meal("local-owner",at,mealFrom(n,value,picked));
        return injection("local-owner",at,new FactCodec.Injection(n,picked==1?FactCodec.InsulinClass.RAPID:FactCodec.InsulinClass.BASAL,value,injectionMealId()));
    }
    private CoreEndpoint endpoint(String service) {
        return new CoreEndpoint("org.glukopapa.v4.lite.core."+service,"org.glukopapa.v4.lite.core",corePin());
    }
    private void submit() {
        if(!available || busy || finishing() || legacyReadOnly(pending) || proofNeedsBoundPort(pending) || !retryAllowed())return;
        Draft proposal;boolean fresh=pending==null;
        if(fresh && status.getParent()!=formFooter)move(status,formFooter,0);
        if(fresh && kind()==Kind.INJECTION) {
            String raw=amount.getText().toString().strip();
            if(!raw.matches("[0-9]{1,7}([.,][0-9]{1,4})?") ||
                new BigDecimal(raw.replace(',','.')).signum()<=0){
                status.setText("Введите фактически записанное количество в ЕД: одно число, без букв. Дробь можно ввести через запятую или точку.");
                return;
            }
        }
        try { proposal=fresh?fromFields():pending; }
        catch(IllegalArgumentException e) {
            status.setText(kind()==Kind.INJECTION?"Укажите название, выберите тип и время уже сделанной инъекции.":"Заполните название, положительное количество, тип и время.");
            return;
        }
        busy=true;updateButtons();
        executor.execute(()->{
            Draft staged=proposal;
            try {
                if(fresh){
                    if(boundTrial)staged=EntryAttemptPort.prepare(this,endpoint("offer"),proposal);
                    if(staged==null){
                        runOnUiThread(()->complete("CORE не выдал разрешение на новую попытку. Отправки не было."));return;
                    }
                    drafts.save(staged);
                }
            }catch(Exception e) { runOnUiThread(()->complete("Черновик не сохранён. Отправки не было."));return; }
            var persisted=staged;
            State sent;
            try { sent=EntryAttemptPort.offer(this,endpoint("offer"),persisted,boundTrial); }
            catch(IllegalArgumentException e) { sent=State.UNAVAILABLE; }
            String text=switch(sent) {
                case STAGED -> "Предложение отправлено. Откройте CORE и подтвердите факт.";
                case BUSY -> "CORE уже показывает предложение. Проверьте его в CORE.";
                case DENIED -> "Нет разрешения в CORE или подпись не совпадает.";
                case INVALID -> "CORE отклонил предложение.";
                case RESTART -> STALE_ATTEMPT;
                case UNAVAILABLE -> "Отправка не подтверждена. Сначала проверьте наличие квитанции.";
            };
            boolean retired=sent==State.RESTART;
            if(retired)rememberRetirement(persisted);
            runOnUiThread(()->{if(finishing())return;pending=persisted;pendingReceipt=retired?ReceiptState.RESTART:null;complete(text);});
        });
    }
    private void rememberRetirement(Draft attempt){
        try{drafts.retire(attempt);}catch(Exception unavailable){
            // CORE still rejects this proof, and the current screen remains read-only.
        }
    }
    private void lookup() {
        if(pending==null || busy || finishing() || proofNeedsBoundPort(pending)) return;
        Draft desired=pending;busy=true;updateButtons();
        executor.execute(()->{
            Receipt receipt;
            // An authenticated client can check an existing legacy receipt before any
            // recovery. CORE applies the same profile/role/grant/epoch checks; never
            // offer or renew the old draft through the retired write route.
            try { receipt=EntryAttemptPort.lookup(this,endpoint("receipts"),desired,boundTrial); }
            catch(IllegalArgumentException e) { receipt=Receipt.absent(ReceiptState.UNAVAILABLE); }
            String text=switch(receipt.state()) {
                case RECEIPT_FOUND -> "Для этой попытки найдена квитанция CORE. Запись проверяйте в Журнале.";
                case NOT_CONFIRMED -> "Квитанции пока нет. Это не подтверждает отсутствие записи.";
                case DENIED -> "CORE не разрешил сверку квитанции.";
                case RESTART -> STALE_ATTEMPT;
                case UNAVAILABLE -> "Квитанция недоступна. Попробуйте сверить позже.";
            };
            var receiptState=receipt.state();
            if(receiptState==ReceiptState.RESTART)rememberRetirement(desired);
            runOnUiThread(()->{
                if(finishing() || pending!=desired)return;
                if(pendingReceipt!=ReceiptState.RECEIPT_FOUND && pendingReceipt!=ReceiptState.RESTART)pendingReceipt=receiptState;
                complete(pendingReceipt==ReceiptState.RESTART?STALE_ATTEMPT:text);
            });
        });
    }
    private void forget() {
        if(pending==null) return;
        new AlertDialog.Builder(this).setTitle("Закрыть локальную попытку?")
            .setMessage("Закрытие не отменяет предложение или сохранённый факт в CORE. Сначала проверьте CORE и Журнал.")
            .setNegativeButton("Оставить",null).setPositiveButton("Закрыть",(d,w)->{
                busy=true;updateButtons();
                executor.execute(()->{
                    drafts.clear();
                    runOnUiThread(()->{
                        if(finishing())return;pending=null;pendingReceipt=null;clearSource();name.setText("");amount.setText("");unit.setSelection(0);at=null;
                        timeLabel.setText("Укажите время факта.");complete("Локальная попытка закрыта.");
                    });
                });
            }).show();
    }
    private void complete(String text) { if(!finishing()){busy=false;status.setText(text);updateButtons();} }
    @Override protected void onDestroy() { executor.shutdown();super.onDestroy(); }
}
