package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.WindowInsets;
import android.widget.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.plate.PortionLedger.Unit;

public final class CoreMealPlanActivity extends Activity {
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private PrivateMealPlan.Snapshot view;
    private TextView status,summary;
    private LinearLayout rows;
    private Button add,fromCatalog,continueDraft;
    private TextView plannedNutrition;
    private long nutritionTicket;
    static final String OPEN_FROM_PANTRY="org.glukopapa.v4.lite.core.OPEN_FROM_PANTRY";
    private static final String CARD_ACTION="org.glukopapa.v4.lite.core.OPEN_PLAN_CARD";
    static final String OPEN_WHOLE_PORTION="org.glukopapa.v4.lite.core.OPEN_WHOLE_PORTION";
    private boolean busy,foreground,pendingPantry,pendingCard,pendingWhole;
    static boolean openFromCard(Activity host,org.glukopapa.v4.lite.plate.ManualCatalog.Version item){
        long epoch=CoreMealWorkflowActivity.activeEpoch(host);
        if(epoch<0||item==null)return false;
        host.startActivity(new android.content.Intent(host,CoreMealPlanActivity.class).setAction(CARD_ACTION)
            .putExtra("card-id",item.id()).putExtra("card-version",item.revision()).putExtra("card-epoch",epoch));
        return true;
    }
    private boolean alive() { return !isFinishing() && !isDestroyed(); }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        pendingPantry=b==null&&OPEN_FROM_PANTRY.equals(getIntent().getAction());
        pendingCard=b==null&&CARD_ACTION.equals(getIntent().getAction());
        pendingWhole=b==null&&OPEN_WHOLE_PORTION.equals(getIntent().getAction());
        if(!WorkLedgerMode.canStart(this)||!new WorkingOwnerState(this).ready()){
            finish();return;
        }
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var dp=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left+dp,bars.top+dp,bars.right+dp,bars.bottom+dp);return i;
        });
        var note=new TextView(this);note.setText("План еды · не запись о съеденном");note.setTextSize(22);box.addView(note);
        status=new TextView(this);box.addView(status);
        summary=new TextView(this);box.addView(summary);
        add=new Button(this);add.setText("Добавить в план");add.setEnabled(false);box.addView(add);
        add.setOnClickListener(v->edit(-1));
        fromCatalog=new Button(this);fromCatalog.setText("Выбрать свой продукт");fromCatalog.setEnabled(false);box.addView(fromCatalog);
        fromCatalog.setOnClickListener(v->chooseProduct(false));
        continueDraft=new Button(this);continueDraft.setText("Открыть план в «Инсулин и приём пищи»");
        continueDraft.setEnabled(false);box.addView(continueDraft);
        continueDraft.setOnClickListener(v->openWorkflow());
        var nutrition=new Button(this);nutrition.setText("Состав плана");
        nutrition.setOnClickListener(v->readPlannedNutrition());box.addView(nutrition);
        var backup=new Button(this);backup.setText("Резервная копия плана");
        backup.setFilterTouchesWhenObscured(true);box.addView(backup);
        backup.setOnClickListener(v->{
            if(!busy && alive() && WorkLedgerMode.canStart(this) && new WorkingOwnerState(this).ready())
                startActivity(new android.content.Intent(this,CorePlanImportActivity.class));
        });
        plannedNutrition=new TextView(this);box.addView(plannedNutrition);
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);box.addView(rows);
        addPlateLink(box,"Каталог продуктов",CorePlateActivity.OPEN_FOOD_CATALOG);
        addPlateLink(box,"Рестораны",CorePlateActivity.OPEN_RESTAURANTS);
        var scroll=new ScrollView(this);scroll.addView(box);setContentView(scroll);box.requestApplyInsets();
    }
    private void addPlateLink(LinearLayout box,String title,String action){
        var link=new Button(this);link.setText(title);link.setFilterTouchesWhenObscured(true);box.addView(link);
        link.setOnClickListener(v->{
            if(busy||!foreground||!alive()||!WorkLedgerMode.canStart(this)||!new WorkingOwnerState(this).ready())return;
            var intent=new Intent(this,CorePlateActivity.class).setAction(action);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(intent);
            finish();
        });
    }
    @Override protected void onResume(){super.onResume();foreground=true;if(add!=null && alive())load();}
    @Override protected void onPause(){foreground=false;super.onPause();}
    private void load() {
        busy=true;add.setEnabled(false);fromCatalog.setEnabled(false);continueDraft.setEnabled(false);
        io.execute(()->{
            try(var p=new PrivateMealPlan(this,"local-owner")) {
                var v=p.load();runOnUiThread(()->{
                    if(!foreground||!alive())return;
                    refresh(v);
                    if(pendingWhole){
                        pendingWhole=false;
                        if(v.rows().size()<PrivateMealPlan.LIMIT)editWhole(-1,null);
                        else status.setText("План заполнен. Уберите строку, чтобы добавить продукт.");
                    }else if(pendingCard){
                        pendingCard=false;
                        openRequestedCard(v);
                    }else if(pendingPantry){
                        pendingPantry=false;
                        if(v.rows().size()<PrivateMealPlan.LIMIT)chooseProduct(true);
                        else status.setText("План заполнен. Уберите строку, чтобы добавить продукт.");
                    }
                });
            } catch(RuntimeException error) {runOnUiThread(()->{if(alive()){busy=false;status.setText("План недоступен.");}});}
        });
    }
    private org.glukopapa.v4.lite.plate.ManualCatalog.Version visibleExact(String id,long version){
        if(id==null||id.isBlank()||id.length()>100||version<1)return null;
        try(var catalog=new org.glukopapa.v4.lite.plate.PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
            return catalog.pantrySnapshot().visible().stream()
                .filter(v->id.equals(v.id())&&v.revision()==version).findFirst().orElse(null);
        }
    }
    private void openRequestedCard(PrivateMealPlan.Snapshot shown){
        if(shown.rows().size()>=PrivateMealPlan.LIMIT){status.setText("План заполнен. Уберите строку, чтобы добавить продукт.");return;}
        var request=getIntent();String id=request.getStringExtra("card-id");
        long epoch=request.getLongExtra("card-epoch",-1),version=request.getLongExtra("card-version",-1);
        io.execute(()->{
            org.glukopapa.v4.lite.plate.ManualCatalog.Version found=null;
            try{if(epoch>=0&&CoreMealWorkflowActivity.activeEpoch(this)==epoch)found=visibleExact(id,version);}
            catch(RuntimeException unavailable){}
            var card=found;
            runOnUiThread(()->{
                if(!foreground||!alive()||busy||view!=shown)return;
                if(card==null||CoreMealWorkflowActivity.activeEpoch(this)!=epoch){
                    status.setText("Выбранная версия карточки больше недоступна.");return;
                }
                edit(-1,card,epoch);
            });
        });
    }
    private void refresh(PrivateMealPlan.Snapshot latest) {
        if(!alive())return;
        view=latest;busy=false;rows.removeAllViews();add.setEnabled(view.rows().size()<PrivateMealPlan.LIMIT);
        refreshPreviewSummary(latest);
        fromCatalog.setEnabled(add.isEnabled());continueDraft.setEnabled(!view.rows().isEmpty());
        status.setText(view.rows().isEmpty()?"План пуст.":"Эти строки не попадут в Журнал.");
        for(int i=0;i<view.rows().size();i++) {
            int ix=i;var row=view.rows().get(i);var button=new Button(this);
            button.setText(row.caption());
            button.setOnClickListener(v->{if(row.direct()!=null)editWhole(ix,row);else edit(ix);});rows.addView(button);
        }
    }
    private long summaryGeneration;
    private void refreshPreviewSummary(PrivateMealPlan.Snapshot target){
        summary.setText("");
        long ticket=++summaryGeneration;
        if(!foreground||!alive())return;
        io.execute(()->{
            var result=PlanSummaryStore.evaluate(this,target);
            runOnUiThread(()->{
                if(ticket!=summaryGeneration||view!=target||!foreground||!alive()||busy)return;
                summary.setText(PlanSummaryStore.displayIfCurrent(this,target,result));
            });
        });
    }
    private void readPlannedNutrition(){
        if(busy || view==null || !alive())return;
        var shown=view;long ticket=++nutritionTicket;
        if(shown.rows().isEmpty()){plannedNutrition.setText("В плане нет строк.");return;}
        plannedNutrition.setText("Проверяю состав выбранных версий…");
        io.execute(()->{
            String result="Состав плана недоступен.";
            try(var cat=new org.glukopapa.v4.lite.plate.PrivateManualCatalog(this,WorkingOwnerState.PROFILE);
                var draft=new PrivateMealPlan(this,WorkingOwnerState.PROFILE)){
                if(draft.load().equals(shown)){
                    var read=PlannedNutrition.read(shown,cat::exact);
                    if(draft.load().equals(shown))result=read;
                }
            }catch(RuntimeException unavailable){}
            var text=result;
            runOnUiThread(()->{
                if(ticket==nutritionTicket && view==shown && !busy && alive() && WorkLedgerMode.canStart(this)
                        && new WorkingOwnerState(this).ready())plannedNutrition.setText(text);
            });
        });
    }
    private void openWorkflow(){
        if(busy||view==null||view.rows().isEmpty()||!alive())return;
        var shown=view;
        busy=true;add.setEnabled(false);fromCatalog.setEnabled(false);continueDraft.setEnabled(false);
        io.execute(()->{
            byte[] key=null;
            long epoch=CoreMealWorkflowActivity.activeEpoch(this);
            if(epoch>=0)try(var db=new PrivateMealPlan(this,WorkingOwnerState.PROFILE)){
                var snapshot=db.load();
                if(snapshot.equals(shown) && !snapshot.rows().isEmpty() && CoreMealWorkflowActivity.activeEpoch(this)==epoch)
                    key=CoreMealWorkflowActivity.stamp(snapshot);
            }catch(java.io.IOException | RuntimeException ignored){}
            byte[] digest=key;
            runOnUiThread(()->{
                if(!alive())return;
                if(digest==null || CoreMealWorkflowActivity.activeEpoch(this)!=epoch){load();return;}
                refresh(shown);
                startActivity(new android.content.Intent(this,CoreMealWorkflowActivity.class)
                    .putExtra("draft-epoch",epoch)
                    .putExtra("draft-revision",shown.revision()).putExtra("draft-digest",digest));
            });
        });
    }
    private void chooseProduct(boolean onlyPantry){chooseProduct(onlyPantry,-1);}
    private void chooseProduct(boolean onlyPantry,int replaceIndex) {
        if(busy || view==null || !alive())return;
        var shown=view;
        if(replaceIndex>=shown.rows().size())return;
        Unit required=replaceIndex<0?null:shown.rows().get(replaceIndex).unit();
        busy=true;add.setEnabled(false);fromCatalog.setEnabled(false);continueDraft.setEnabled(false);
        io.execute(()->{
            try(var db=new org.glukopapa.v4.lite.plate.PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                long epoch=CoreMealWorkflowActivity.activeEpoch(this);
                if(epoch<0)throw new IllegalStateException("Profile not ready");
                var pantry=db.pantrySnapshot();
                if(CoreMealWorkflowActivity.activeEpoch(this)!=epoch)throw new IllegalStateException("Profile changed");
                var products=pantry.visible().stream().filter(v->required==null||v.product().basis()==required).toList();
                runOnUiThread(()->{
                    if(!foreground||!alive())return;
                    refresh(shown);
                    if(products.isEmpty()){status.setText(required==null?"В каталоге нет видимых продуктов.":"В каталоге нет видимых карточек с той же единицей.");return;}
                    showCatalogPicker(products,pantry.selected(),onlyPantry,replaceIndex,epoch,shown);
                });
            }catch(RuntimeException failure){
                runOnUiThread(()->{if(alive()){refresh(shown);status.setText("Каталог недоступен.");}});
            }
        });
    }
    private void showCatalogPicker(java.util.List<org.glukopapa.v4.lite.plate.ManualCatalog.Version> products,
                                   java.util.Set<String> pantryIds,boolean onlyPantry,int replaceIndex,long epoch,PrivateMealPlan.Snapshot shown) {
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);panel.setPadding(pad,0,pad,0);
        var search=new EditText(this);search.setHint("Поиск своего продукта");search.setContentDescription("Поиск своего продукта");
        search.setSingleLine(true);search.setSaveEnabled(false);
        search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});panel.addView(search);
        var pantry=new CheckBox(this);pantry.setText("Только из холодильника");pantry.setChecked(onlyPantry);panel.addView(pantry);
        var empty=new TextView(this);panel.addView(empty);
        var results=new ListView(this);panel.addView(results,new LinearLayout.LayoutParams(-1,pad*16));
        var visible=new ArrayList<org.glukopapa.v4.lite.plate.ManualCatalog.Version>();
        var adapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,new ArrayList<>());
        results.setAdapter(adapter);
        Runnable filter=()->{
            String q=search.getText().toString().strip().toLowerCase(java.util.Locale.ROOT);
            visible.clear();adapter.setNotifyOnChange(false);adapter.clear();
            for(var p:products){
                if(pantry.isChecked()&&!pantryIds.contains(p.id()))continue;
                if(!p.displayName().toLowerCase(java.util.Locale.ROOT).contains(q) &&
                   !p.declaredSource().toLowerCase(java.util.Locale.ROOT).contains(q))continue;
                visible.add(p);
                adapter.add(p.displayName()+" · "+(p.product().basis()==Unit.G?"г":"мл")+" · "+p.declaredSource());
            }
            adapter.notifyDataSetChanged();
            empty.setText(visible.isEmpty()?(pantry.isChecked()?"В холодильнике нет подходящих видимых продуктов.":"Ничего не найдено."):
                "Найдено: "+visible.size());
        };
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){filter.run();}
            public void afterTextChanged(android.text.Editable s){}
        });
        pantry.setOnCheckedChangeListener((button,checked)->filter.run());
        var dialog=new AlertDialog.Builder(this).setTitle(replaceIndex<0?"Свои продукты":"Карточка для строки плана").setView(panel)
            .setNegativeButton("Отмена",null).create();
        results.setOnItemClickListener((parent,row,i,id)->{
            if(!alive()||!foreground||busy||i<0||i>=visible.size())return;
            if(view!=shown){
                dialog.dismiss();status.setText("План изменился. Откройте выбор карточки заново.");return;
            }
            var chosen=visible.get(i);
            dialog.dismiss();edit(replaceIndex,chosen,epoch);
        });
        filter.run();
        dialog.show();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN |
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    private static EditText wholeField(LinearLayout box,String label,CharSequence text,boolean decimal){
        var field=new EditText(box.getContext());field.setContentDescription(label);field.setHint(label);
        field.setSingleLine(true);field.setSaveEnabled(false);field.setText(text);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(decimal?12:120)});
        if(decimal)ExactDecimalField.configure(field);
        box.addView(field);return field;
    }
    private static String showWhole(BigDecimal n){return n==null?"":n.toPlainString();}
    private static BigDecimal wholeValue(EditText field){
        String text=field.getText().toString().strip().replace(',','.');
        if(text.isEmpty())return null;
        if(!text.matches("[0-9]{1,5}(\\.[0-9]{1,3})?"))throw new IllegalArgumentException();
        return new BigDecimal(text);
    }
    private void editWhole(int index,PrivateMealPlan.Row prior){
        if(busy||view==null||!foreground||!alive())return;
        var expected=view;
        var existing=prior==null?null:prior.direct();
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var scroll=new ScrollView(this);scroll.addView(box);
        var title=wholeField(box,"Название порции",prior==null?"":prior.label(),false);
        var c=wholeField(box,"Углеводы всей порции, г",existing==null?"":showWhole(existing.carbs()),true);
        var p=wholeField(box,"Белки всей порции, г",existing==null?"":showWhole(existing.protein()),true);
        var f=wholeField(box,"Жиры всей порции, г",existing==null?"":showWhole(existing.fat()),true);
        var e=wholeField(box,"Энергия всей порции, ккал",existing==null?"":showWhole(existing.kcal()),true);
        var help=new TextView(this);help.setText("Состав всей порции. Пустые поля не считаются нулями.");box.addView(help);
        var builder=new AlertDialog.Builder(this).setTitle("БЖУ всей порции").setView(scroll)
            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить в план",null);
        if(prior!=null)builder.setNeutralButton("Убрать из плана",(d,w)->{if(view==expected)change(index,null);});
        var dialog=builder.create();dialog.show();
        var save=dialog.getButton(AlertDialog.BUTTON_POSITIVE);save.setFilterTouchesWhenObscured(true);
        save.setOnClickListener(v->{
            if(!foreground||!alive()||busy||view!=expected)return;
            try{
                var draft=PrivateMealPlan.Row.whole(title.getText().toString(),
                    new PrivateMealPlan.Direct(wholeValue(c),wholeValue(p),wholeValue(f),wholeValue(e)));
                dialog.dismiss();change(index,draft);
            }catch(IllegalArgumentException invalid){help.setText("Укажите название и хотя бы одно допустимое значение.");}
        });
    }
    private void edit(int index){edit(index,null);}
    private void edit(int index,org.glukopapa.v4.lite.plate.ManualCatalog.Version catalog) {edit(index,catalog,-1);}
    private void edit(int index,org.glukopapa.v4.lite.plate.ManualCatalog.Version catalog,long cardEpoch) {
        if(busy || view==null)return;
        var shown=view;
        var prior=index<0?null:shown.rows().get(index);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var label=new EditText(this);label.setHint("Название в плане");label.setContentDescription("Название в плане");
        label.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});label.setSingleLine(true);label.setSaveEnabled(false);box.addView(label);
        var q=new EditText(this);q.setHint("Количество в плане");q.setContentDescription("Количество в плане");
        q.setSingleLine(true);q.setSaveEnabled(false);
        ExactDecimalField.configure(q);box.addView(q);
        var unit=new Spinner(this);unit.setContentDescription("Единица плана");
        var ua=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"Выберите единицу","Граммы","Миллилитры"});
        ua.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);unit.setAdapter(ua);box.addView(unit);
        var hint=new TextView(this);box.addView(hint);
        if(prior!=null){label.setText(prior.label());q.setText(prior.quantity().toPlainString());unit.setSelection(prior.unit()==Unit.G?1:2);}
        if(catalog!=null){
            label.setText(catalog.displayName());label.setEnabled(false);
            unit.setSelection(catalog.product().basis()==Unit.G?1:2);unit.setEnabled(false);
        }
        if(catalog!=null || (prior!=null && prior.catalog()!=null)){label.setEnabled(false);unit.setEnabled(false);}
        Button link=null;
        if(prior!=null&&prior.catalog()==null&&catalog==null){
            link=new Button(this);link.setText("Привязать карточку с той же единицей");box.addView(link);
        }
        if(prior!=null&&catalog!=null)hint.setText("Количество взято из сохранённой строки. Проверьте карточку и подтвердите изменение.");
        if(cardEpoch>=0&&catalog!=null)hint.setText("Источник: "+catalog.declaredSource()+" · Версия карточки: "+catalog.revision());
        var builder=new AlertDialog.Builder(this).setTitle("Строка плана").setView(box).setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить в план",null);
        if(prior!=null)builder.setNeutralButton("Убрать из плана",(d,w)->change(index,null));
        var dialog=builder.create();
        dialog.show();
        if(link!=null)link.setOnClickListener(v->{dialog.dismiss();chooseProduct(false,index);});
        var primary=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        primary.setFilterTouchesWhenObscured(true);
        primary.setOnClickListener(v->{
            if(cardEpoch>=0&&(!foreground||busy||view!=shown)){
                dialog.dismiss();status.setText("План изменился. Откройте выбор карточки заново.");return;
            }
            String n=q.getText().toString().strip().replace(',','.');
            try {
                int picked=unit.getSelectedItemPosition();
                if(picked==0 || !n.matches("[0-9]{1,7}(\\.[0-9]{1,3})?")) throw new IllegalArgumentException();
                var intended=new PrivateMealPlan.Row(label.getText().toString(),picked==1?Unit.G:Unit.ML,new BigDecimal(n),
                    catalog!=null?new PrivateMealPlan.CatalogRef(catalog.id(),catalog.revision(),catalog.declaredSource())
                        :(prior==null?null:prior.catalog()));
                dialog.dismiss();change(index,intended,cardEpoch);
            } catch(IllegalArgumentException wrong) { hint.setText("Укажите название, положительное количество и единицу."); }
        });
    }
    private void change(int index,PrivateMealPlan.Row value) {change(index,value,-1);}
    private void change(int index,PrivateMealPlan.Row value,long cardEpoch) {
        if(busy || view==null)return;
        summaryGeneration++;summary.setText("");
        nutritionTicket++;plannedNutrition.setText("");
        var expected=view;
        var list=new ArrayList<>(expected.rows());
        if(index<0 && value!=null) list.add(value);
        else if(value==null) list.remove(index);
        else list.set(index,value);
        busy=true;add.setEnabled(false);fromCatalog.setEnabled(false);continueDraft.setEnabled(false);
        io.execute(()->{
            try(var p=new PrivateMealPlan(this,"local-owner")) {
                PrivateMealPlan.Snapshot written;
                if(cardEpoch<0) {
                    written=p.store(expected.revision(),list);
                } else {
                    var link=value==null?null:value.catalog();
                    if(link==null || CoreMealWorkflowActivity.activeEpoch(this)!=cardEpoch) {
                        rejectSelectedCard(expected);return;
                    }
                    try(var catalog=new org.glukopapa.v4.lite.plate.PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                        written=catalog.commitWhileVisible(link.id(),link.revision(),()->{
                            if(CoreMealWorkflowActivity.activeEpoch(this)!=cardEpoch)return null;
                            return p.store(expected.revision(),list);
                        });
                    }
                    if(written==null){rejectSelectedCard(expected);return;}
                }
                runOnUiThread(()->refresh(written));
            } catch(RuntimeException failure) {
                runOnUiThread(()->{if(alive()){status.setText("Не удалось изменить план. Читаю заново.");load();}});
            }
        });
    }
    private void rejectSelectedCard(PrivateMealPlan.Snapshot expected){
        runOnUiThread(()->{if(alive()&&foreground){refresh(expected);status.setText("Выбранная версия карточки больше недоступна.");}});
    }
    @Override protected void onStop(){
        summaryGeneration++;if(summary!=null)summary.setText("");
        nutritionTicket++;if(plannedNutrition!=null)plannedNutrition.setText("");
        super.onStop();
    }
    @Override protected void onDestroy() { io.shutdown();super.onDestroy(); }
}
