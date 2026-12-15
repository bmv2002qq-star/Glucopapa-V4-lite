package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.*;
import java.math.BigDecimal;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.PortionLedger.Unit;
import org.glukopapa.v4.lite.plate.PrivateManualCatalog;

/** Non-calculating LOW entry: exact declared composition, no CGM reads and no fact writes. */
public final class CoreLowReferenceActivity extends Activity {
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private TextView info;
    private Button choose, showPortion;
    private EditText amount;
    private TextView portion;
    private ManualCatalog.Version selected;
    private AlertDialog products;
    private boolean foreground;
    private long generation;

    private boolean ready(){return foreground&&!isFinishing()&&!isDestroyed()&&
        WorkLedgerMode.canStart(this)&&new WorkingOwnerState(this).ready();}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=line(body,"Низкий сахар");title.setTextSize(25);title.setAccessibilityHeading(true);
        line(body,"Текущий сахар");
        line(body,"На этом экране нет подтверждённых показаний CGM.");
        var source=new Button(this);source.setText("Открыть состояние CGM");body.addView(source);
        source.setOnClickListener(v->{if(ready())startActivity(new Intent(this,WorkSourceStatusActivity.class));});
        line(body,"Состав продукта");
        info=line(body,"Выберите свой продукт, чтобы посмотреть указанный состав.");
        choose=new Button(this);choose.setText("Выбрать продукт из каталога");body.addView(choose);
        choose.setOnClickListener(v->readProducts());
        amount=new EditText(this);amount.setSingleLine(true);amount.setSaveEnabled(false);
        ExactDecimalField.configure(amount);body.addView(amount);
        showPortion=new Button(this);showPortion.setText("Показать углеводы в указанной порции");body.addView(showPortion);
        showPortion.setOnClickListener(v->readPortion());
        portion=line(body,"");
        amount.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                if(selected!=null){generation++;portion.setText("");showPortion.setEnabled(!s.toString().isBlank());}
            }
            public void afterTextChanged(android.text.Editable e){}
        });
        clearPortion();
        line(body,"Прогноз сахара недоступен. Подбор количества и запись в журнал с этого экрана не выполняются.");
        var scroll=new ScrollView(this);scroll.addView(body);setContentView(scroll);body.requestApplyInsets();
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(!ready()){finish();return;}
        choose.setEnabled(true);
    }
    private void readProducts(){
        if(!ready()||products!=null&&products.isShowing())return;
        long token=++generation;choose.setEnabled(false);
        io.execute(()->{
            try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                var list=db.visible();
                runOnUiThread(()->{
                    if(!ready()||token!=generation)return;
                    if(list.isEmpty()){
                        info.setText("В каталоге нет видимых своих продуктов.");choose.setEnabled(true);return;
                    }
                    String[] names=list.stream().map(p->p.displayName()+" · "+p.declaredSource()+" · "+
                        (p.product().basis()==Unit.G?"100 г":"100 мл")).toArray(String[]::new);
                    products=new AlertDialog.Builder(this).setTitle("Свои продукты").setItems(names,(d,n)->{
                        if(!ready()||token!=generation)return;
                        var p=list.get(n);
                        readSelected(p.id(),p.revision());
                    }).setNegativeButton("Отмена",null).create();
                    products.setOnDismissListener(d->{if(ready()&&token==generation)choose.setEnabled(true);});
                    products.show();
                });
            }catch(RuntimeException error){
                runOnUiThread(()->{if(ready()&&token==generation){info.setText("Каталог недоступен.");choose.setEnabled(true);}});
            }
        });
    }
    private void readSelected(String id,long revision){
        clearPortion();
        long token=++generation;
        io.execute(()->{
            ManualCatalog.Version found=null;
            String shown="Карточка изменилась или скрыта. Выберите продукт снова.";
            try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                for(var p:db.visible()){
                    if(!id.equals(p.id())||revision!=p.revision())continue;
                    var basis=p.product().basis()==Unit.G?"100 г":"100 мл";
                    found=p;
                    BigDecimal carbs=p.product().per100().carbsG();
                    shown=p.displayName()+"\nИсточник: "+p.declaredSource()+"\nВерсия: "+p.revision()+
                        "\nУглеводы на "+basis+": "+(carbs==null?"не указаны":carbs.toPlainString()+" г");
                    break;
                }
            }catch(RuntimeException error){shown="Каталог недоступен.";}
            String value=shown;var verified=found;
            runOnUiThread(()->{
                if(!ready()||token!=generation)return;
                info.setText(value);choose.setEnabled(true);
                selected=verified;
                if(verified!=null){
                    String unit=verified.product().basis()==Unit.G?"г":"мл";
                    amount.setHint("Количество порции, "+unit);amount.setContentDescription("Количество порции, "+unit);
                    amount.setVisibility(android.view.View.VISIBLE);showPortion.setVisibility(android.view.View.VISIBLE);
                }
            });
        });
    }
    private void readPortion(){
        var expected=selected;
        if(!ready()||expected==null)return;
        String raw=amount.getText().toString().strip().replace(',','.');
        final BigDecimal quantity;
        try{
            if(!raw.matches("[0-9]{1,7}(\\.[0-9]{1,3})?"))throw new IllegalArgumentException();
            quantity=new BigDecimal(raw);
            if(quantity.signum()<=0)throw new IllegalArgumentException();
        }catch(IllegalArgumentException invalid){portion.setText("Укажите положительное количество порции.");return;}
        long token=++generation;
        portion.setText("");
        io.execute(()->{
            String result="Карточка изменилась или скрыта. Выберите продукт снова.";
            try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                for(var p:db.visible()){
                    if(!expected.id().equals(p.id())||expected.revision()!=p.revision())continue;
                    var part=new org.glukopapa.v4.lite.plate.PortionLedger.Portion("reference",p.product(),p.product().basis(),quantity);
                    var total=org.glukopapa.v4.lite.plate.PortionLedger.nutrition(java.util.List.of(part)).carbsG();
                    result="Углеводы в указанной порции: "+(total.unknownCount()!=0||total.knownSum()==null
                        ?"не указаны":total.knownSum().stripTrailingZeros().toPlainString()+" г");
                    break;
                }
            }catch(RuntimeException unavailable){result="Состав порции недоступен.";}
            String value=result;
            runOnUiThread(()->{if(ready()&&token==generation&&selected==expected)portion.setText(value);});
        });
    }
    private void clearPortion(){
        selected=null;amount.setText("");amount.setVisibility(android.view.View.GONE);
        showPortion.setVisibility(android.view.View.GONE);showPortion.setEnabled(false);portion.setText("");
    }
    @Override protected void onStop(){
        foreground=false;generation++;
        if(products!=null)products.dismiss();
        if(amount!=null)clearPortion();
        if(info!=null)info.setText("Выберите свой продукт, чтобы посмотреть указанный состав.");
        super.onStop();
    }
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private TextView line(LinearLayout owner,String value){var v=new TextView(this);v.setText(value);owner.addView(v);return v;}
}
