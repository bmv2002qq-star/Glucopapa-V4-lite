package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.*;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.plate.PrivateManualCatalog;

public final class CorePantryActivity extends Activity {
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private TextView status;
    private EditText search;
    private LinearLayout rows;
    private Button more,clearHidden;
    private PrivateManualCatalog.PantrySnapshot snapshot;
    private boolean busy,foreground;
    private long token;
    private int count=30;
    private boolean ready(){return !isFinishing()&&!isDestroyed()&&WorkLedgerMode.canStart(this)&&new WorkingOwnerState(this).ready();}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        if(!ready()){finish();return;}
        var scroll=new ScrollView(this);var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);scroll.addView(body);
        int pad=16*(int)Math.ceil(getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            body.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=line(body,"Что есть в холодильнике дома");title.setTextSize(22);title.setAccessibilityHeading(true);
        line(body,"Отметьте свои продукты. Список хранится на этом устройстве.");
        status=line(body,"");
        clearHidden=new Button(this);clearHidden.setText("Снять отметки со скрытых");
        clearHidden.setFilterTouchesWhenObscured(true);clearHidden.setVisibility(android.view.View.GONE);
        body.addView(clearHidden);clearHidden.setOnClickListener(v->{
            if(busy||!ready()||snapshot==null||snapshot.visibleSelected()==snapshot.selected().size())return;
            new android.app.AlertDialog.Builder(this).setTitle("Снять отметки со скрытых?")
                .setMessage("Карточки останутся в каталоге. Удалятся только их отметки в холодильнике.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Снять отметки",(dialog,which)->query(null,false,true)).show();
        });
        var plan=new Button(this);plan.setText("Выбрать продукты для плана");
        plan.setFilterTouchesWhenObscured(true);body.addView(plan);
        plan.setOnClickListener(v->{
            if(foreground&&!busy&&ready())
                startActivity(new android.content.Intent(this,CoreMealPlanActivity.class)
                    .setAction(CoreMealPlanActivity.OPEN_FROM_PANTRY));
        });
        search=new EditText(this);search.setSingleLine(true);search.setHint("Поиск своих продуктов");
        search.setContentDescription("Поиск своих продуктов");body.addView(search);
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int b,int c){count=30;if(!busy)render();}
            public void afterTextChanged(android.text.Editable e){}
        });
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);body.addView(rows);
        more=new Button(this);more.setText("Показать ещё");body.addView(more);
        more.setOnClickListener(v->{count+=30;render();});more.setVisibility(android.view.View.GONE);
        setContentView(scroll);body.requestApplyInsets();
    }
    @Override protected void onResume(){super.onResume();foreground=true;if(!ready()){finish();return;}if(rows!=null)query(null,false);}
    @Override protected void onPause(){foreground=false;token++;super.onPause();}
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private void query(org.glukopapa.v4.lite.plate.ManualCatalog.Version target,boolean checked){
        query(target,checked,false);
    }
    private void query(org.glukopapa.v4.lite.plate.ManualCatalog.Version target,boolean checked,boolean removeHidden){
        if(!foreground || !ready() || (busy && (target!=null || removeHidden)))return;
        long read=++token;busy=true;search.setEnabled(false);more.setEnabled(false);clearHidden.setVisibility(android.view.View.GONE);rows.removeAllViews();
        status.setText("Читаю список…");
        io.execute(()->{
            String error="";PrivateManualCatalog.PantrySnapshot result=null;
            try(var db=new PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                if(removeHidden)db.removeHiddenPantry();
                if(target!=null){
                    try{if(!db.setPantry(target.id(),target.revision(),checked))error="Можно отметить не более 20 продуктов.";}
                    catch(RuntimeException stale){error="Карточка изменилась. Список обновлён.";}
                }
                result=db.pantrySnapshot();
            }catch(RuntimeException unavailable){error="Список недоступен.";}
            var data=result;var message=error;
            runOnUiThread(()->{
                if(read!=token||!foreground||!ready())return;
                snapshot=data;busy=false;search.setEnabled(data!=null);more.setEnabled(data!=null);render();
                if(!message.isEmpty())status.append("\n"+message);
            });
        });
    }
    private void render(){
        if(snapshot==null||busy)return;
        rows.removeAllViews();
        int selected=snapshot.selected().size();
        status.setText("Отмечено: "+selected+" из 20");
        boolean hasHidden=snapshot.visibleSelected()<selected;
        clearHidden.setVisibility(hasHidden?android.view.View.VISIBLE:android.view.View.GONE);
        if(hasHidden)status.append("\nСкрытых среди отмеченных: "+(selected-snapshot.visibleSelected()));
        String filter=search.getText().toString().strip().toLowerCase(java.util.Locale.ROOT);
        var filtered=snapshot.visible().stream().filter(v->(v.displayName()+" "+v.declaredSource())
            .toLowerCase(java.util.Locale.ROOT).contains(filter)).toList();
        if(filtered.isEmpty())line(rows,snapshot.visible().isEmpty()?"Нет видимых собственных продуктов.":"Ничего не найдено.");
        more.setVisibility(filtered.size()>count?android.view.View.VISIBLE:android.view.View.GONE);
        for(int i=0;i<Math.min(count,filtered.size());i++){
            var v=filtered.get(i);var check=new CheckBox(this);
            check.setText(v.displayName()+" · "+v.declaredSource());
            check.setChecked(snapshot.selected().contains(v.id()));check.setFilterTouchesWhenObscured(true);rows.addView(check);
            check.setOnCheckedChangeListener((button,isChecked)->query(v,isChecked));
        }
    }
    private TextView line(LinearLayout group,String text){var v=new TextView(this);v.setText(text);group.addView(v);return v;}
}
