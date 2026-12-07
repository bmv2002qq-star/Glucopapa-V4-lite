package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.plate.PortionLedger.Unit;

public final class MealPlanActivity extends Activity {
    static final String LABEL="gp4-plan-label",UNIT="gp4-plan-unit";
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private PrivateMealPlan.Snapshot view;
    private TextView status;
    private LinearLayout rows;
    private Button add;
    private boolean busy;
    private boolean alive() { return !isFinishing() && !isDestroyed(); }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var dp=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left+dp,bars.top+dp,bars.right+dp,bars.bottom+dp);return i;
        });
        var note=new TextView(this);note.setText("План еды · не запись о съеденном");note.setTextSize(22);box.addView(note);
        status=new TextView(this);box.addView(status);
        add=new Button(this);add.setText("Добавить в план");add.setEnabled(false);box.addView(add);
        add.setOnClickListener(v->edit(-1));
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);box.addView(rows);
        var scroll=new ScrollView(this);scroll.addView(box);setContentView(scroll);box.requestApplyInsets();
        load();
    }
    private void load() {
        busy=true;add.setEnabled(false);
        io.execute(()->{
            try(var p=new PrivateMealPlan(this,"local-owner")) {
                var v=p.load();runOnUiThread(()->refresh(v));
            } catch(RuntimeException error) {runOnUiThread(()->{if(alive()){busy=false;status.setText("План недоступен.");}});}
        });
    }
    private void refresh(PrivateMealPlan.Snapshot latest) {
        if(!alive())return;
        view=latest;busy=false;rows.removeAllViews();add.setEnabled(view.rows().size()<PrivateMealPlan.LIMIT);
        status.setText(view.rows().isEmpty()?"План пуст.":"Эти строки не попадут в Журнал.");
        for(int i=0;i<view.rows().size();i++) {
            int ix=i;var row=view.rows().get(i);var button=new Button(this);
            button.setText(row.label()+" · "+row.quantity().toPlainString()+(row.unit()==Unit.G?" г":" мл"));
            button.setOnClickListener(v->edit(ix));rows.addView(button);
        }
    }
    private void edit(int index) {
        if(busy || view==null)return;
        var shown=view;
        var prior=index<0?null:shown.rows().get(index);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        var label=new EditText(this);label.setHint("Название в плане");label.setContentDescription("Название в плане");
        label.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});label.setSingleLine(true);label.setSaveEnabled(false);box.addView(label);
        var q=new EditText(this);q.setHint("Количество в плане");q.setContentDescription("Количество в плане");
        q.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});q.setSaveEnabled(false);
        q.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);box.addView(q);
        var unit=new Spinner(this);unit.setContentDescription("Единица плана");
        var ua=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"Выберите единицу","Граммы","Миллилитры"});
        ua.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);unit.setAdapter(ua);box.addView(unit);
        var hint=new TextView(this);box.addView(hint);
        if(prior!=null){label.setText(prior.label());q.setText(prior.quantity().toPlainString());unit.setSelection(prior.unit()==Unit.G?1:2);}
        var builder=new AlertDialog.Builder(this).setTitle("Строка плана").setView(box).setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить в план",null);
        if(prior!=null)builder.setNeutralButton("Убрать из плана",(d,w)->change(index,null));
        var dialog=builder.create();
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(prior!=null){
            var copy=new Button(this);copy.setText("Взять название из плана");
            copy.setFilterTouchesWhenObscured(true);box.addView(copy);
            copy.setOnClickListener(v->{dialog.dismiss();useSavedName(shown,index);});
        }
        dialog.show();
        var primary=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        primary.setFilterTouchesWhenObscured(true);
        primary.setOnClickListener(v->{
            String n=q.getText().toString().strip().replace(',','.');
            try {
                int picked=unit.getSelectedItemPosition();
                if(picked==0 || !n.matches("[0-9]{1,7}(\\.[0-9]{1,3})?")) throw new IllegalArgumentException();
                var intended=new PrivateMealPlan.Row(label.getText().toString(),picked==1?Unit.G:Unit.ML,new BigDecimal(n));
                dialog.dismiss();change(index,intended);
            } catch(IllegalArgumentException wrong) { hint.setText("Укажите название, положительное количество и единицу."); }
        });
    }
    private void useSavedName(PrivateMealPlan.Snapshot shown,int index){
        if(busy || view!=shown)return;
        busy=true;add.setEnabled(false);
        io.execute(()->{
            try(var p=new PrivateMealPlan(this,"local-owner")){
                var latest=p.load();
                runOnUiThread(()->{
                    if(!alive())return;
                    if(latest.revision()!=shown.revision()){
                        refresh(latest);status.setText("План изменился. Выберите строку снова.");return;
                    }
                    var row=latest.rows().get(index);
                    // This is just a manual-entry convenience, never a plan-to-fact conversion.
                    setResult(RESULT_OK,new android.content.Intent().putExtra(LABEL,row.label())
                        .putExtra(UNIT,row.unit().name()));
                    finish();
                });
            }catch(RuntimeException failure){runOnUiThread(()->{if(alive())load();});}
        });
    }
    private void change(int index,PrivateMealPlan.Row value) {
        if(busy || view==null)return;
        var expected=view;
        var list=new ArrayList<>(expected.rows());
        if(index<0 && value!=null) list.add(value);
        else if(value==null) list.remove(index);
        else list.set(index,value);
        busy=true;add.setEnabled(false);
        io.execute(()->{
            try(var p=new PrivateMealPlan(this,"local-owner")) {
                var written=p.store(expected.revision(),list);runOnUiThread(()->refresh(written));
            } catch(RuntimeException failure) {
                runOnUiThread(()->{if(alive()){status.setText("Не удалось изменить план. Читаю заново.");load();}});
            }
        });
    }
    @Override protected void onDestroy() { io.shutdown();super.onDestroy(); }
}
