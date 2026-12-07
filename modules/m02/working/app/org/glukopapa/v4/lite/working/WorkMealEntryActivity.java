package org.glukopapa.v4.lite.working;

import android.app.AlertDialog;
import android.text.InputType;
import android.text.InputFilter;
import android.view.WindowManager;
import android.widget.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.PortionLedger;
import org.glukopapa.v4.lite.plate.PrivateManualCatalog;

public final class WorkMealEntryActivity extends WorkEntryActivity {
    private final java.util.concurrent.ExecutorService catalogExecutor=Executors.newSingleThreadExecutor();
    private ManualCatalog.Version selected;
    private Button browse,add,manual,plan;
    private AlertDialog catalogDialog;
    @Override protected WorkingFactProposalClient.Kind kind() { return WorkingFactProposalClient.Kind.MEAL; }
    @Override protected String corePin() { return EntryCorePin.SHA; }
    @Override protected void addModuleControls(LinearLayout box) {
        var row=new LinearLayout(this);box.addView(row);
        browse=button(row,"Каталог еды",this::loadCatalog);
        add=button(row,"Новый продукт",()->edit(null));
        plan=button(box,"План еды",()->startActivity(new android.content.Intent(this,MealPlanActivity.class)));
        manual=button(box,"Вернуться к ручному вводу",()->{selected=null;replaceNameAndUnit("",0);});
    }
    private Button button(LinearLayout row,String title,Runnable fn) {
        var b=new Button(this);b.setText(title);b.setOnClickListener(v->fn.run());row.addView(b);return b;
    }
    @Override protected boolean sourceSelected() { return selected!=null; }
    @Override protected void clearSource() { selected=null; }
    @Override protected void moduleBusyChanged() {
        boolean okay=inputUnlocked();
        if(browse!=null)browse.setEnabled(okay);
        if(add!=null)add.setEnabled(okay);
        if(manual!=null) {
            manual.setVisibility(selected==null?android.view.View.GONE:android.view.View.VISIBLE);
            manual.setEnabled(okay);
        }
    }
    @Override protected FactCodec.Meal mealFrom(String n,BigDecimal q,int unit) {
        return selected==null?super.mealFrom(n,q,unit):CatalogPortion.meal(selected,q,unit);
    }
    private void loadCatalog() {
        if(!inputUnlocked()) return;
        catalogExecutor.execute(()->{
            List<ManualCatalog.Version> rows;
            try(var catalog=new PrivateManualCatalog(this,"local-owner")) { rows=catalog.visible(); }
            catch(RuntimeException error) { runOnUiThread(()->{if(inputUnlocked())setModuleMessage("Каталог недоступен.");});return; }
            runOnUiThread(()->{
                if(!inputUnlocked())return;
                if(rows.isEmpty()) { setModuleMessage("Каталог пуст. Добавьте продукт с этикетки.");return; }
                String[] labels=rows.stream().map(x->x.displayName()+" · "+x.declaredSource()).toArray(String[]::new);
                show(new AlertDialog.Builder(this).setTitle("Каталог еды").setItems(labels,(dlg,i)->product(rows.get(i)))
                    .setNegativeButton("Закрыть",null).create());
            });
        });
    }
    private void product(ManualCatalog.Version entry) {
        if(!inputUnlocked())return;
        show(new AlertDialog.Builder(this).setTitle(entry.displayName())
            .setMessage("Источник: "+entry.declaredSource()+"\nВерсия: "+entry.revision())
            .setPositiveButton("Выбрать продукт",(d,w)->choose(entry))
            .setNeutralButton("Изменить",(d,w)->edit(entry))
            .setNegativeButton("Скрыть",(d,w)->askHidden(entry)).create());
    }
    private void choose(ManualCatalog.Version item) {
        if(!inputUnlocked())return;
        selected=item;
        replaceNameAndUnit(item.displayName(),item.product().basis()==PortionLedger.Unit.G?1:2);
        setModuleMessage("Выбран продукт из каталога. Укажите съеденное количество и время.");
    }
    private void askHidden(ManualCatalog.Version item) {
        show(new AlertDialog.Builder(this).setTitle("Скрыть продукт?")
            .setMessage("Прежние записи и версии останутся.")
            .setNegativeButton("Отмена",null).setPositiveButton("Скрыть продукт",(dlg,w)->catalogExecutor.execute(()->{
                try(var db=new PrivateManualCatalog(this,"local-owner")) {
                    db.setHidden(item.id(),item.revision(),true);
                    runOnUiThread(()->{
                        if(!inputUnlocked())return;
                        if(selected!=null && selected.id().equals(item.id())){selected=null;replaceNameAndUnit("",0);}
                        setModuleMessage("Продукт скрыт.");
                    });
                } catch(RuntimeException failure){runOnUiThread(()->{if(inputUnlocked())setModuleMessage("Не удалось скрыть продукт. Откройте каталог снова.");});}
            })).create());
    }
    private void edit(ManualCatalog.Version entry) {
        if(!inputUnlocked())return;
        var sc=new ScrollView(this);var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);sc.addView(box);
        var name=field(box,"Название продукта",120,false);
        var source=field(box,"Источник на этикетке",170,false);
        var unit=new Spinner(this);unit.setContentDescription("Единица каталога");
        var units=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"Основа","На 100 г","На 100 мл"});
        units.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);unit.setAdapter(units);box.addView(unit);
        var carbs=field(box,"Углеводы на 100",14,true);var protein=field(box,"Белки на 100",14,true);
        var fat=field(box,"Жиры на 100",14,true);var kcal=field(box,"ккал на 100",14,true);
        var guidance=new TextView(this);guidance.setText("Пустое поле означает, что значение неизвестно.");box.addView(guidance);
        if(entry!=null) {
            name.setText(entry.displayName());source.setText(entry.declaredSource());
            unit.setSelection(entry.product().basis()==PortionLedger.Unit.G?1:2);
            var v=entry.product().per100();put(carbs,v.carbsG());put(protein,v.proteinG());put(fat,v.fatG());put(kcal,v.kcal());
        }
        var dialog=new AlertDialog.Builder(this).setTitle(entry==null?"Новый продукт":"Новая версия продукта")
            .setView(sc).setNegativeButton("Отмена",null).setPositiveButton("Сохранить продукт",null).create();
        show(dialog);
        var submit=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        submit.setFilterTouchesWhenObscured(true);
        submit.setOnClickListener(clicked->{
            if(!inputUnlocked()) { dialog.dismiss();return; }
            if(unit.getSelectedItemPosition()<1){guidance.setText("Выберите основу этикетки.");return;}
            ManualCatalog.ManualEntry values;
            try {
                values=new ManualCatalog.ManualEntry(text(name),text(source),unit.getSelectedItemPosition()==1?
                    PortionLedger.Unit.G:PortionLedger.Unit.ML,text(carbs),text(protein),text(fat),text(kcal));
            } catch(IllegalArgumentException error) {guidance.setText("Нужны название и источник.");return;}
            submit.setEnabled(false);
            catalogExecutor.execute(()->{
                try(var db=new PrivateManualCatalog(this,"local-owner")) {
                    var saved=entry==null?db.create(UUID.randomUUID().toString(),values):db.edit(entry.id(),entry.revision(),values);
                    runOnUiThread(()->{if(isFinishing() || isDestroyed())return;dialog.dismiss();choose(saved);});
                } catch(RuntimeException failure) {runOnUiThread(()->{
                    if(isFinishing() || isDestroyed())return;
                    guidance.setText("Проверьте значения и актуальность версии.");submit.setEnabled(true);
                });}
            });
        });
    }
    private static String text(EditText e) { return e.getText().toString(); }
    private static void put(EditText e,BigDecimal n) { if(n!=null)e.setText(n.toPlainString()); }
    private EditText field(LinearLayout box,String hint,int cap,boolean decimal) {
        var t=new EditText(this);t.setSingleLine(true);t.setSaveEnabled(false);t.setHint(hint);t.setContentDescription(hint);
        t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(cap)});
        if(decimal)t.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(t);return t;
    }
    private void show(AlertDialog dialog) {
        catalogDialog=dialog;
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    @Override protected void onStop() {
        if(catalogDialog!=null){catalogDialog.dismiss();catalogDialog=null;}
        super.onStop();
    }
    @Override protected void onDestroy() { catalogExecutor.shutdown();super.onDestroy(); }
}
