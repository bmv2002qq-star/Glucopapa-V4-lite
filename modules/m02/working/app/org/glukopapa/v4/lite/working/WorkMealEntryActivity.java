package org.glukopapa.v4.lite.working;

import android.app.AlertDialog;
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
    private static final int MAX_PLATE_ROWS=8;
    private static final int FROM_PLAN=2747;
    private final java.util.concurrent.ExecutorService catalogExecutor=Executors.newSingleThreadExecutor();
    private ManualCatalog.Version selected;
    private Button browse,add,manual,plan,plate,portionPreview,appendCatalog;
    private FactCodec.Meal prepared;
    private AlertDialog catalogDialog;
    private long catalogGeneration;
    private boolean catalogVisible;
    @Override protected WorkingFactProposalClient.Kind kind() { return WorkingFactProposalClient.Kind.MEAL; }
    @Override protected String corePin() { return EntryCorePin.SHA; }
    @Override protected void addModuleControls(LinearLayout box) {
        var row=new LinearLayout(this);box.addView(row);
        browse=button(row,"Каталог еды",this::loadCatalog);
        add=button(row,"Новый продукт",()->edit(null));
        var modes=new LinearLayout(this);box.addView(modes);
        plan=button(modes,"План еды",()->startActivityForResult(new android.content.Intent(this,MealPlanActivity.class),FROM_PLAN));
        plate=button(modes,"Состав тарелки",this::openPlate);
        appendCatalog=button(box,"Добавить из каталога",this::loadCatalogForPlate);
        portionPreview=button(box,"БЖУ и калории порции",this::showNutritionPreview);
        manual=button(box,"Вернуться к ручному вводу",this::clearMealSelection);
    }
    private Button button(LinearLayout row,String title,Runnable fn) {
        var b=new Button(this);b.setText(title);b.setOnClickListener(v->fn.run());row.addView(b);return b;
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=FROM_PLAN || result!=RESULT_OK || data==null || prepared!=null || !inputUnlocked())return;
        var title=data.getStringExtra(MealPlanActivity.LABEL);
        String unit=data.getStringExtra(MealPlanActivity.UNIT);
        if(prepareManualEntry(title,"G".equals(unit)?1:"ML".equals(unit)?2:0))
            setModuleMessage("Из плана взяты только название и единица. Укажите съеденное количество и время.");
    }
    @Override protected boolean sourceSelected() {return selected!=null || prepared!=null;}
    @Override protected FactCodec.Meal preparedMeal(){return prepared;}
    @Override protected void clearSource() { catalogGeneration++;selected=null;prepared=null; }
    private void clearMealSelection(){
        if(!inputUnlocked())return;
        clearSource();clearEnteredAmount();resetEnteredTime();replaceNameAndUnit("",0);
    }
    private void openPlate(){
        if(!inputUnlocked())return;
        var initial=prepared;
        // Editing an existing composition is still the same unconfirmed meal.
        final boolean preserveTime=selected==null;
        var manualInput=initial==null && selected==null
            ?new ManualPlateDialog.ManualInput(enteredLabel(),enteredAmountText(),enteredUnit()):null;
        if(selected!=null){
            try {
                initial=CatalogPortion.meal(selected,enteredQuantity(),enteredUnit());
            }catch(IllegalArgumentException invalid){
                setModuleMessage("Укажите количество продукта из каталога перед добавлением в состав.");
                return;
            }
        }
        catalogGeneration++; // Do not let a pending catalog open replace this editor.
        show(ManualPlateDialog.build(this,initial,manualInput,meal->{
            if(!inputUnlocked())return;
            selected=null;prepared=meal;clearEnteredAmount();
            if(!preserveTime)resetEnteredTime();
            replaceNameAndUnit("Состав тарелки: "+meal.items().size(),0);
            setModuleMessage("Состав внесён в форму. Проверьте время и отправьте на подтверждение.");
        }));
    }
    @Override protected void moduleBusyChanged() {
        boolean okay=inputUnlocked();
        boolean hasPlate=prepared!=null;
        if(browse!=null)browse.setEnabled(okay && !hasPlate);
        if(plate!=null)plate.setEnabled(okay);
        if(add!=null)add.setEnabled(okay && !hasPlate);
        if(plan!=null)plan.setEnabled(okay && !hasPlate);
        if(appendCatalog!=null){
            appendCatalog.setVisibility(hasPlate?android.view.View.VISIBLE:android.view.View.GONE);
            appendCatalog.setEnabled(okay && hasPlate && prepared.items().size()<MAX_PLATE_ROWS);
        }
        if(portionPreview!=null) {
            boolean hasNutritionSource=selected!=null || hasPlate;
            portionPreview.setVisibility(hasNutritionSource?android.view.View.VISIBLE:android.view.View.GONE);
            portionPreview.setText(hasPlate?"БЖУ и калории всей тарелки":"БЖУ и калории порции");
            portionPreview.setEnabled(okay && hasNutritionSource);
        }
        if(manual!=null) {
            manual.setVisibility(selected==null && prepared==null?android.view.View.GONE:android.view.View.VISIBLE);
            manual.setText(hasPlate?"Сбросить состав тарелки":"Вернуться к ручному вводу");
            manual.setEnabled(okay);
        }
    }
    private void showNutritionPreview(){
        if(!catalogVisible || !inputUnlocked() || !hasWindowFocus() ||
                (catalogDialog!=null && catalogDialog.isShowing()))return;
        if(prepared!=null){
            final FactCodec.Nutrients totals;
            try {totals=prepared.totals();}
            catch(IllegalArgumentException invalid){
                setModuleMessage("Не удалось отобразить итог для этого состава.");
                return;
            }
            show(new AlertDialog.Builder(this).setTitle("Пищевая ценность всей тарелки")
                .setMessage(nutritionLines(totals)+"\n\n"
                    +"Если значение отсутствует хотя бы у одного продукта, итог по нему не указан. "
                    +"В журнал ничего не записано.")
                .setPositiveButton("Закрыть",null).create());
            return;
        }
        if(selected==null)return;
        final FactCodec.MealLine row;
        try {
            row=CatalogPortion.meal(selected,enteredQuantity(),enteredUnit()).items().get(0);
        }catch(IllegalArgumentException invalid){
            setModuleMessage("Укажите допустимое количество для порции из каталога.");
            return;
        }
        var portion=row.portion().stripTrailingZeros().toPlainString().replace('.',',');
        var unit=row.unit()==FactCodec.Unit.G?" г":" мл";
        var lines=row.productId()+" · "+portion+unit+"\n\n"
            +nutritionLines(row.nutrients())+"\n\n"
            +"По выбранной версии этикетки. В журнал ничего не записано.";
        show(new AlertDialog.Builder(this).setTitle("Состав указанной порции")
            .setMessage(lines).setPositiveButton("Закрыть",null).create());
    }
    private static String nutritionLines(FactCodec.Nutrients n){
        return nutrient("Углеводы",n.carbsG()," г")+"\n"
            +nutrient("Белки",n.proteinG()," г")+"\n"
            +nutrient("Жиры",n.fatG()," г")+"\n"
            +nutrient("Энергия",n.kcal()," ккал");
    }
    @Override protected FactCodec.Meal mealFrom(String n,BigDecimal q,int unit) {
        return selected==null?super.mealFrom(n,q,unit):CatalogPortion.meal(selected,q,unit);
    }
    private boolean appendCurrent(FactCodec.Meal base,long generation) {
        return catalogVisible && !isDestroyed() && inputUnlocked() && generation==catalogGeneration
            && base!=null && prepared==base && base.planId()==null && base.items().size()<MAX_PLATE_ROWS;
    }
    private boolean activeAppendDialog(AlertDialog dialog,FactCodec.Meal base,long generation) {
        var window=dialog.getWindow();
        return appendCurrent(base,generation) && catalogDialog==dialog && dialog.isShowing()
            && window!=null && window.getDecorView().hasWindowFocus();
    }
    private void loadCatalogForPlate() {
        var base=prepared;
        if(!hasWindowFocus() || (catalogDialog!=null && catalogDialog.isShowing())
            || !appendCurrent(base,catalogGeneration))return;
        long generation=++catalogGeneration;
        catalogExecutor.execute(()->{
            List<ManualCatalog.Version> rows;
            try(var catalog=new PrivateManualCatalog(this,"local-owner")) {
                rows=catalog.visible();
            }catch(RuntimeException error){
                runOnUiThread(()->{
                    if(appendCurrent(base,generation) && hasWindowFocus())setModuleMessage("Каталог недоступен.");
                });
                return;
            }
            runOnUiThread(()->{
                if(!appendCurrent(base,generation) || !hasWindowFocus()
                    || (catalogDialog!=null && catalogDialog.isShowing()))return;
                if(rows.isEmpty()){setModuleMessage("В каталоге нет видимых продуктов.");return;}
                catalogSearch(rows,false,false,base,generation);
            });
        });
    }
    private void catalogPortionForPlate(ManualCatalog.Version version,FactCodec.Meal base,long generation) {
        if(!appendCurrent(base,generation))return;
        boolean grams=version.product().basis()==PortionLedger.Unit.G;
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        labelLine(body,"Источник: "+version.declaredSource()+"\nВерсия: "+version.revision());
        var input=field(body,grams?"Съеденное количество, г":"Съеденное количество, мл",12,true);
        var status=new TextView(this);body.addView(status);
        body.setFocusableInTouchMode(true);body.requestFocus();
        var dialog=new AlertDialog.Builder(this).setTitle(version.displayName())
            .setView(body).setNegativeButton("Отмена",null)
            .setPositiveButton("Добавить в состав",null).create();
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        show(dialog);
        var submit=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        submit.setFilterTouchesWhenObscured(true);
        submit.setOnClickListener(v->{
            if(!activeAppendDialog(dialog,base,generation))return;
            try {
                String number=text(input).trim().replace(',','.');
                if(!number.matches("[0-9]{1,7}(\\.[0-9]{1,4})?"))throw new IllegalArgumentException("Invalid amount");
                var frozen=CatalogPortion.meal(version,new BigDecimal(number),grams?1:2).items().get(0);
                var rows=new java.util.ArrayList<>(base.items());
                var identifiers=new java.util.HashSet<String>();
                for(var row:rows)identifiers.add(row.rowId());
                String id=null;
                for(int n=1;n<=MAX_PLATE_ROWS;n++){
                    String candidate="actual-"+n;
                    if(!identifiers.contains(candidate)){id=candidate;break;}
                }
                if(id==null || rows.size()>=MAX_PLATE_ROWS)throw new IllegalArgumentException("Too many rows");
                rows.add(new FactCodec.MealLine(id,frozen.productId(),frozen.source(),frozen.version(),
                    frozen.unit(),frozen.portion(),frozen.nutrients()));
                var next=new FactCodec.Meal(rows,null);
                if(!activeAppendDialog(dialog,base,generation))return;
                catalogGeneration++;
                dialog.dismiss();
                // A catalog row edits the same unconfirmed meal, not its occurrence.
                selected=null;prepared=next;clearEnteredAmount();
                replaceNameAndUnit("Состав тарелки: "+next.items().size(),0);
                setModuleMessage("Порция добавлена в состав. Проверьте время и отправьте на подтверждение.");
            }catch(IllegalArgumentException invalid){
                status.setText("Укажите допустимое съеденное количество.");
            }
        });
    }
    private void loadCatalog() { loadCatalog(false); }
    private void loadCatalog(boolean hidden) {
        if(!catalogVisible || !inputUnlocked() || prepared!=null)return;
        long generation=++catalogGeneration;
        catalogExecutor.execute(()->{
            List<ManualCatalog.Version> rows;
            boolean other;
            try(var catalog=new PrivateManualCatalog(this,"local-owner")) {
                rows=hidden?catalog.hidden():catalog.visible();
                other=hidden || !catalog.hidden().isEmpty();
            }catch(RuntimeException error){runOnUiThread(()->{if(catalogVisible && generation==catalogGeneration && inputUnlocked() && prepared==null)setModuleMessage("Каталог недоступен.");});return;}
            runOnUiThread(()->{
                if(!catalogVisible || generation!=catalogGeneration || !inputUnlocked() || prepared!=null)return;
                if(rows.isEmpty() && !other){
                    setModuleMessage("Каталог пуст. Добавьте продукт с этикетки.");return;
                }
                catalogSearch(rows,hidden,other,null,generation);
            });
        });
    }
    private static String key(String text){
        return java.text.Normalizer.normalize(text.strip(),java.text.Normalizer.Form.NFC)
            .toLowerCase(java.util.Locale.ROOT).replace('ё','е');
    }
    private void catalogSearch(List<ManualCatalog.Version> entries,boolean hidden,boolean other,FactCodec.Meal base,long generation) {
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        var query=field(body,"Поиск по названию или источнику",120,false);
        var summary=new TextView(this);body.addView(summary);
        var list=new ListView(this);
        int height=Math.round(220*getResources().getDisplayMetrics().density);
        body.addView(list,new LinearLayout.LayoutParams(-1,height));
        var filtered=new java.util.ArrayList<ManualCatalog.Version>();
        Runnable refresh=()->{
            String needle=key(text(query));
            filtered.clear();
            for(var item:entries)if(key(item.displayName()).contains(needle) || key(item.declaredSource()).contains(needle))
                filtered.add(item);
            var labels=filtered.stream().map(x->x.displayName()+" · "+x.declaredSource()).toArray(String[]::new);
            list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
            summary.setText(labels.length==0?"Ничего не найдено.":"Найдено: "+labels.length);
        };
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){refresh.run();}
            public void afterTextChanged(android.text.Editable s){}
        });
        refresh.run();
        var builder=new AlertDialog.Builder(this).setTitle(base!=null?"Добавить из каталога":hidden?"Скрытые продукты":"Каталог еды")
            .setView(body).setNegativeButton("Закрыть",null);
        if(base==null && other)builder.setNeutralButton(hidden?"Видимые продукты":"Скрытые продукты",(d,w)->loadCatalog(!hidden));
        var dialog=builder.create();
        list.setOnItemClickListener((view,node,pos,id)->{
            if(pos<0 || pos>=filtered.size())return;
            if(base!=null){
                if(!activeAppendDialog(dialog,base,generation))return;
                var version=filtered.get(pos);dialog.dismiss();
                catalogPortionForPlate(version,base,generation);
            }else{
                if(!catalogVisible || !inputUnlocked() || prepared!=null || catalogGeneration!=generation
                    || catalogDialog!=dialog || !dialog.isShowing())return;
                var version=filtered.get(pos);dialog.dismiss();
                if(hidden)chooseToRestore(version);else product(version);
            }
        });
        body.setFocusableInTouchMode(true);body.requestFocus();
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        show(dialog);
    }
    private void chooseToRestore(ManualCatalog.Version item) {
        show(new AlertDialog.Builder(this).setTitle("Вернуть продукт в каталог?")
            .setMessage(item.displayName()+" · "+item.declaredSource()+"\nВерсия: "+item.revision())
            .setNegativeButton("Отмена",null).setPositiveButton("Вернуть в каталог",(dlg,w)->changeVisibility(item,false)).create());
    }
    private void product(ManualCatalog.Version entry) {
        if(!inputUnlocked())return;
        var scroll=new ScrollView(this);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int padding=Math.round(24*getResources().getDisplayMetrics().density);
        box.setPadding(padding,padding,padding,padding);
        scroll.addView(box);
        labelLine(box,"Источник: "+entry.declaredSource()+"\nВерсия: "+entry.revision());
        labelLine(box,entry.product().basis()==PortionLedger.Unit.G?"На 100 г":"На 100 мл");
        var nutrients=entry.product().per100();
        labelLine(box,nutrient("Углеводы",nutrients.carbsG()," г"));
        labelLine(box,nutrient("Белки",nutrients.proteinG()," г"));
        labelLine(box,nutrient("Жиры",nutrients.fatG()," г"));
        labelLine(box,nutrient("Энергия",nutrients.kcal()," ккал"));
        show(new AlertDialog.Builder(this).setTitle(entry.displayName())
            .setView(scroll)
            .setPositiveButton("Выбрать продукт",(d,w)->choose(entry))
            .setNeutralButton("Изменить",(d,w)->edit(entry))
            .setNegativeButton("Скрыть",(d,w)->askHidden(entry)).create());
    }
    private void labelLine(LinearLayout view,String text){
        var value=new TextView(this);value.setText(text);value.setTextSize(16);view.addView(value);
    }
    private static String nutrient(String name,BigDecimal value,String unit){
        return name+": "+(value==null?"не указано":value.stripTrailingZeros().toPlainString().replace('.',',')+unit);
    }
    private void choose(ManualCatalog.Version item) {
        if(!inputUnlocked() || prepared!=null)return;
        catalogGeneration++;
        clearEnteredAmount();resetEnteredTime();
        prepared=null;selected=item;
        replaceNameAndUnit(item.displayName(),item.product().basis()==PortionLedger.Unit.G?1:2);
        setModuleMessage("Выбран продукт из каталога. Укажите съеденное количество и время.");
    }
    private void askHidden(ManualCatalog.Version item) {
        show(new AlertDialog.Builder(this).setTitle("Скрыть продукт?")
            .setMessage("Прежние записи и версии останутся.")
            .setNegativeButton("Отмена",null).setPositiveButton("Скрыть продукт",(dlg,w)->changeVisibility(item,true)).create());
    }
    private void changeVisibility(ManualCatalog.Version item,boolean hide){
        if(!inputUnlocked())return;
        catalogExecutor.execute(()->{
            try(var db=new PrivateManualCatalog(this,"local-owner")) {
                db.changeVisibility(item.id(),item.revision(),hide);
                runOnUiThread(()->{
                    if(!catalogVisible || !inputUnlocked())return;
                    if(hide && selected!=null && selected.id().equals(item.id()))clearMealSelection();
                    setModuleMessage(hide?"Продукт скрыт.":"Продукт возвращён в каталог.");
                });
            }catch(RuntimeException failure){runOnUiThread(()->{
                if(inputUnlocked())setModuleMessage("Каталог изменился. Откройте его снова.");
            });}
        });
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
                    runOnUiThread(()->{
                        if(!catalogVisible || !inputUnlocked() || catalogDialog!=dialog || !dialog.isShowing())return;
                        boolean keepPortion=prepared!=null || hasEnteredFactFields(selected==null);
                        dialog.dismiss();
                        if(keepPortion){
                            setModuleMessage("Продукт сохранён в каталоге. Введённая порция не изменена.");
                        }else choose(saved);
                    });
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
        if(decimal)ExactDecimalField.configure(t);
        else t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(cap)});
        box.addView(t);return t;
    }
    private void show(AlertDialog dialog) {
        catalogDialog=dialog;
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    @Override protected void onStart(){super.onStart();catalogVisible=true;}
    @Override protected void onPause(){catalogGeneration++;super.onPause();}
    @Override protected void onStop() {
        catalogVisible=false;catalogGeneration++;
        if(catalogDialog!=null){catalogDialog.dismiss();catalogDialog=null;}
        super.onStop();
    }
    @Override protected void onDestroy() { catalogExecutor.shutdown();super.onDestroy(); }
}
