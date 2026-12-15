package org.glukopapa.v4.lite.working;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputFilter;
import android.widget.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.PortionLedger.Unit;
import org.glukopapa.v4.lite.plate.PrivateManualCatalog;

/** Local owner catalog only. Does not create a food fact or compute a treatment. */
public final class CoreOwnedCatalogActivity extends Activity {
    static final String PLATE_CREATE="org.glukopapa.v4.lite.core.PLATE_CREATE";
    static final String PLATE_FAVORITES="org.glukopapa.v4.lite.core.PLATE_FAVORITES";
    private boolean pendingPlateCreate;
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private static final int PAGE_SIZE=30;
    private TextView status,matchStatus;
    private EditText search;
    private Button more;
    private String loadedNotice="";
    private List<PrivateManualCatalog.CatalogCard> loaded=List.of();
    private int shown=PAGE_SIZE;
    private LinearLayout list;
    private Button add,visibility,favorites;
    private boolean hiddenView,onlyFavorites;
    private AlertDialog editing;
    private boolean busy;
    private boolean ready(){return !isFinishing()&&!isDestroyed()&&WorkLedgerMode.canStart(this)&&new WorkingOwnerState(this).ready();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(!ready()){finish();return;}
        pendingPlateCreate=state==null && PLATE_CREATE.equals(getIntent().getAction());
        onlyFavorites=PLATE_FAVORITES.equals(getIntent().getAction());
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setOnApplyWindowInsetsListener((v,i)->{
            var b=i.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(b.left+16,b.top+16,b.right+16,b.bottom+16); return i;
        });
        line(body,"Мои продукты").setTextSize(24);
        status=line(body,"");
        add=new Button(this);add.setText("Новый продукт");body.addView(add);
        add.setFilterTouchesWhenObscured(true);add.setOnClickListener(v->edit(null));
        visibility=new Button(this);visibility.setText("Скрытые продукты");body.addView(visibility);
        visibility.setOnClickListener(v->{if(!busy){hiddenView=!hiddenView;load("");}});
        favorites=new Button(this);body.addView(favorites);
        favorites.setOnClickListener(v->{if(!busy && !hiddenView){onlyFavorites=!onlyFavorites;load("");}});
        search=field(body,"Поиск по названию и источнику",120,false);
        search.setEnabled(false);
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){shown=PAGE_SIZE;if(!busy)render();}
            public void afterTextChanged(android.text.Editable e){}
        });
        body.setFocusableInTouchMode(true);body.requestFocus();
        matchStatus=line(body,"");
        list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);body.addView(list);
        more=new Button(this);more.setText("Показать ещё");more.setVisibility(android.view.View.GONE);body.addView(more);
        more.setOnClickListener(v->{if(!busy){shown+=PAGE_SIZE;render();}});
        var sc=new ScrollView(this);sc.addView(body);setContentView(sc);body.requestApplyInsets();
        load("");
    }
    private TextView line(LinearLayout parent,String text){
        var v=new TextView(this);v.setText(text);parent.addView(v);return v;
    }
    private void load(String note){
        if(!ready())return;busy=true;add.setEnabled(false);visibility.setEnabled(false);favorites.setEnabled(false);
        search.setEnabled(false);more.setEnabled(false);
        boolean hidden=hiddenView,only=onlyFavorites;
        io.execute(()->{
            try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                var rows=hidden?db.hidden().stream().map(v->new PrivateManualCatalog.CatalogCard(v,false)).toList():db.visibleCards(only);
                runOnUiThread(()->show(rows,note));
            }catch(RuntimeException unavailable){runOnUiThread(()->show(List.of(),"Каталог недоступен."));}
        });
    }
    private void show(List<PrivateManualCatalog.CatalogCard> products,String note){
        if(!ready())return;
        busy=false;add.setEnabled(!hiddenView);visibility.setEnabled(true);
        search.setEnabled(true);more.setEnabled(true);
        loaded=products;loadedNotice=note;shown=PAGE_SIZE;
        render();
        if(pendingPlateCreate){
            pendingPlateCreate=false;
            if(note.isEmpty())edit(null);
        }
    }
    private void render(){
        if(!ready()||busy)return;
        var products=loaded;String note=loadedNotice;
        list.removeAllViews();
        visibility.setText(hiddenView?"Видимые продукты":"Скрытые продукты");
        status.setText(note.isEmpty()?(hiddenView?(products.isEmpty()?"Скрытых продуктов нет.":"Скрытые продукты: "+products.size()):(products.isEmpty()?"Собственных продуктов пока нет.":"Собственные продукты: "+products.size())):note);
        favorites.setVisibility(hiddenView?android.view.View.GONE:android.view.View.VISIBLE);
        favorites.setEnabled(!hiddenView);
        favorites.setText(onlyFavorites?"Все видимые продукты":"Только избранное");
        if(note.isEmpty() && !hiddenView && onlyFavorites)
            status.setText(products.isEmpty()?"В избранном нет видимых продуктов.":"Избранных продуктов: "+products.size());
        String query=fold(search.getText().toString().strip());
        var matched=products.stream().filter(c->query.isEmpty()
            || fold(c.version().displayName()).contains(query)
            || fold(c.version().declaredSource()).contains(query))
            // A stable sort keeps the catalog order within each group before the page is cut.
            .sorted((a,b)->hiddenView?0:Boolean.compare(b.favorite(),a.favorite())).toList();
        matchStatus.setText(query.isEmpty()?"":(matched.isEmpty()?"По запросу ничего не найдено.":"По запросу найдено: "+matched.size()));
        more.setVisibility(matched.size()>shown?android.view.View.VISIBLE:android.view.View.GONE);
        for(int i=0;i<Math.min(shown,matched.size());i++){
            var card=matched.get(i);var p=card.version();
            var row=new LinearLayout(this);list.addView(row);
            // Distinguish same-name cards before editing, hiding or moving either into a plan.
            String identity=cardBasis(p)+" · "+p.declaredSource();
            var b=new Button(this);b.setText(p.displayName()+"\n"+identity);b.setAllCaps(false);
            b.setFilterTouchesWhenObscured(true);
            row.addView(b,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
            b.setOnClickListener(v->details(p));
            if(!hiddenView){
                var star=new Button(this);star.setText(card.favorite()?"★":"☆");
                star.setContentDescription((card.favorite()?"Убрать из избранного: ":"В избранное: ")+p.displayName()+" · "+identity);
                star.setFilterTouchesWhenObscured(true);row.addView(star);
                star.setOnClickListener(v->saveFavorite(p,!card.favorite()));
            }
        }
    }
    private static String fold(String value){
        return java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFC).toLowerCase(java.util.Locale.ROOT);
    }
    private void saveFavorite(ManualCatalog.Version product,boolean desired) {
        if(!ready()||busy||hiddenView)return;
        busy=true;add.setEnabled(false);visibility.setEnabled(false);favorites.setEnabled(false);
        io.execute(()->{
            try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                db.setFavorite(product.id(),product.revision(),desired);
                runOnUiThread(()->load(""));
            }catch(RuntimeException e){runOnUiThread(()->load("Не удалось сохранить избранное."));}
        });
    }
    private static String cardBasis(ManualCatalog.Version item){
        return item.product().basis()==Unit.G?"100 г":"100 мл";
    }
    private void details(ManualCatalog.Version item){
        if(!ready()||busy)return;
        var n=item.product().per100();
        String basis=cardBasis(item);
        boolean unhide=hiddenView;
        var builder=new AlertDialog.Builder(this).setTitle(item.displayName())
            .setMessage("Источник: "+item.declaredSource()+"\nВерсия: "+item.revision()+"\nНа "+basis+"\n"
              +"Углеводы: "+value(n.carbsG())+"\nБелки: "+value(n.proteinG())+"\nЖиры: "+value(n.fatG())+"\nКалории: "+value(n.kcal())
              +"\nИсточник указан вручную. Состав и аллергены не проверены приложением.")
            .setNeutralButton(unhide?"Вернуть в каталог":"Изменить",null)
            .setNegativeButton(unhide?null:"Скрыть",null).setPositiveButton("Закрыть",null);
        Button toPlan=null;
        if(!unhide){
            toPlan=new Button(this);toPlan.setText("Добавить в черновик");
            toPlan.setFilterTouchesWhenObscured(true);
            builder.setView(toPlan);
        }
        var details=builder.show();
        if(toPlan!=null)toPlan.setOnClickListener(v->{
            if(!ready()||busy)return;
            if(CoreMealPlanActivity.openFromCard(this,item))details.dismiss();
        });
        var change=details.getButton(AlertDialog.BUTTON_NEUTRAL);
        change.setFilterTouchesWhenObscured(true);
        change.setOnClickListener(v->{details.dismiss();if(unhide)confirmVisibility(item,false);else edit(item);});
        if(!unhide){
            var hide=details.getButton(AlertDialog.BUTTON_NEGATIVE);hide.setFilterTouchesWhenObscured(true);
            hide.setOnClickListener(v->{details.dismiss();confirmVisibility(item,true);});
        }
    }
    private void confirmVisibility(ManualCatalog.Version item,boolean hide){
        if(!ready()||busy)return;
        String action=hide?"Скрыть продукт":"Вернуть продукт";
        var confirm=new AlertDialog.Builder(this).setTitle(action+"?")
            .setMessage(item.displayName()).setNegativeButton("Отмена",null)
            .setPositiveButton(action,null).show();
        var button=confirm.getButton(AlertDialog.BUTTON_POSITIVE);
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(v->{
            if(!ready()||busy)return;
            confirm.dismiss();busy=true;add.setEnabled(false);visibility.setEnabled(false);
            io.execute(()->{
                try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                    db.setHidden(item.id(),item.revision(),hide);
                    runOnUiThread(()->load(hide?"Продукт скрыт.":"Продукт возвращён."));
                }catch(RuntimeException e){runOnUiThread(()->load("Не удалось подтвердить изменение."));}
            });
        });
    }
    private static String value(java.math.BigDecimal n){return n==null?"не указаны":n.toPlainString();}
    private EditText field(LinearLayout form,String label,int max,boolean decimal){
        var f=new EditText(this);f.setHint(label);f.setContentDescription(label);f.setSingleLine(true);f.setSaveEnabled(false);
        if(decimal)ExactDecimalField.configure(f);
        f.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});form.addView(f);return f;
    }
    private void edit(ManualCatalog.Version original){
        if(!ready()||busy||editing!=null&&editing.isShowing())return;
        var form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        var scroll=new ScrollView(this);scroll.addView(form);
        var name=field(form,"Название продукта",120,false);
        var source=field(form,"Источник состава",230,false);
        var basis=new Spinner(this);basis.setContentDescription("Основа состава");
        var adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"Основа состава","100 г","100 мл"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);basis.setAdapter(adapter);form.addView(basis);
        var carbs=field(form,"Углеводы на 100",15,true);var protein=field(form,"Белки на 100",15,true);
        var fat=field(form,"Жиры на 100",15,true);var kcal=field(form,"Калории на 100",15,true);
        var error=line(form,"");
        if(original!=null){
            name.setText(original.displayName());source.setText(original.declaredSource());
            basis.setSelection(original.product().basis()==Unit.G?1:2);
            var n=original.product().per100();
            prefill(carbs,n.carbsG());prefill(protein,n.proteinG());
            prefill(fat,n.fatG());prefill(kcal,n.kcal());
        }
        editing=new AlertDialog.Builder(this).setTitle(original==null?"Свой продукт":"Изменить продукт").setView(scroll)
            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить продукт",null).create();
        editing.show();
        var save=editing.getButton(AlertDialog.BUTTON_POSITIVE);save.setFilterTouchesWhenObscured(true);
        save.setOnClickListener(v->{
            if(!ready()||busy||!editing.isShowing())return;
            final ManualCatalog.ManualEntry input;
            try {
                int selected=basis.getSelectedItemPosition();
                if(selected<1)throw new IllegalArgumentException();
                input=new ManualCatalog.ManualEntry(name.getText().toString(),source.getText().toString(),
                    selected==1?Unit.G:Unit.ML,carbs.getText().toString(),protein.getText().toString(),
                    fat.getText().toString(),kcal.getText().toString());
                ManualCatalog.materializeVersion(WorkingOwnerState.PROFILE,"preflight",1,input);
            }catch(RuntimeException invalid){error.setText("Проверьте название, источник, единицу и числа.");return;}
            var id=original==null?UUID.randomUUID().toString():original.id();
            editing.dismiss();busy=true;add.setEnabled(false);visibility.setEnabled(false);
            io.execute(()->{
                try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                    if(original==null)db.create(id,input);else db.edit(id,original.revision(),input);
                    runOnUiThread(()->load("Продукт сохранён."));
                }catch(RuntimeException unavailable){runOnUiThread(()->load("Не удалось подтвердить сохранение."));}
            });
        });
    }
    private static void prefill(EditText field,java.math.BigDecimal n){field.setText(n==null?"":n.toPlainString());}
    @Override protected void onDestroy(){if(editing!=null)editing.dismiss();io.shutdownNow();super.onDestroy();}
}
