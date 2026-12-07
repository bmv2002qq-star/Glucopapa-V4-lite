package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Manual recorded-food composition only, no nutrition or insulin calculations. */
final class ManualPlateDialog {
    private static final int LIMIT=8;
    private record Inputs(LinearLayout row,EditText name,EditText amount,Spinner unit){}
    private ManualPlateDialog(){}
    static AlertDialog build(Activity screen,FactCodec.Meal previous,Consumer<FactCodec.Meal> use) {
        var outer=new ScrollView(screen);
        var body=new LinearLayout(screen);body.setOrientation(LinearLayout.VERTICAL);outer.addView(body);
        var lines=new LinearLayout(screen);lines.setOrientation(LinearLayout.VERTICAL);body.addView(lines);
        var add=new Button(screen);add.setText("Добавить продукт в состав");body.addView(add);
        var warning=new TextView(screen);body.addView(warning);
        var inputs=new ArrayList<Inputs>();
        if(previous!=null)for(var meal:previous.items())append(screen,lines,add,inputs,meal);
        if(inputs.isEmpty())append(screen,lines,add,inputs,null);
        add.setEnabled(inputs.size()<LIMIT);
        add.setOnClickListener(v->{
            if(inputs.size()<LIMIT){
                append(screen,lines,add,inputs,null);
                outer.post(()->outer.fullScroll(android.view.View.FOCUS_DOWN));
            }
        });
        var dialog=new AlertDialog.Builder(screen).setTitle("Фактический состав тарелки")
            .setView(outer).setNegativeButton("Отмена",null).setPositiveButton("Внести состав",null).create();
        dialog.setOnShowListener(d->{
            var confirm=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            confirm.setFilterTouchesWhenObscured(true);
            confirm.setOnClickListener(v->{
                try{
                    var meals=new ArrayList<FactCodec.MealLine>(inputs.size());
                    for(var row:inputs){
                        var name=row.name().getText().toString().strip();
                        var qty=row.amount().getText().toString().strip().replace(',','.');
                        int picked=row.unit().getSelectedItemPosition();
                        if(name.isBlank() || name.codePoints().anyMatch(ch->Character.isISOControl(ch)||Character.getType(ch)==Character.FORMAT)
                            || !qty.matches("[0-9]{1,7}(\\.[0-9]{1,4})?") || picked<1)throw new IllegalArgumentException();
                        var portion=new BigDecimal(qty);
                        meals.add(new FactCodec.MealLine("actual-"+(meals.size()+1),name,"manual","v1",
                            picked==1?FactCodec.Unit.G:FactCodec.Unit.ML,portion,new FactCodec.Nutrients(null,null,null,null)));
                    }
                    if(meals.isEmpty())throw new IllegalArgumentException();
                    var fact=new FactCodec.Meal(meals,null);
                    dialog.dismiss();use.accept(fact);
                }catch(IllegalArgumentException invalid){warning.setText("Заполните все строки: название, количество больше нуля и единицу.");}
            });
        });
        return dialog;
    }
    private static void append(Activity c,LinearLayout host,Button add,List<Inputs> inputs,FactCodec.MealLine prior){
        var group=new LinearLayout(c);group.setOrientation(LinearLayout.VERTICAL);host.addView(group);
        var name=field(c,"Название в составе",120,false);group.addView(name);
        var amount=field(c,"Съедено в составе",12,true);group.addView(amount);
        var unit=new Spinner(c);unit.setContentDescription("Единица состава");group.addView(unit);
        var choices=new ArrayAdapter<>(c,android.R.layout.simple_spinner_dropdown_item,new String[]{"Выберите единицу","Граммы","Миллилитры"});
        unit.setAdapter(choices);
        var entry=new Inputs(group,name,amount,unit);inputs.add(entry);label(inputs);
        if(prior!=null){
            name.setText(prior.productId());amount.setText(prior.portion().toPlainString());
            unit.setSelection(prior.unit()==FactCodec.Unit.G?1:2);
        }
        var remove=new Button(c);remove.setText("Убрать продукт из состава");group.addView(remove);
        remove.setOnClickListener(v->{
            if(inputs.size()==1){name.setText("");amount.setText("");unit.setSelection(0);return;}
            inputs.remove(entry);host.removeView(group);label(inputs);add.setEnabled(inputs.size()<LIMIT);
        });
        add.setEnabled(inputs.size()<LIMIT);
    }
    private static void label(List<Inputs> inputs){
        for(int i=0;i<inputs.size();i++){
            var row=inputs.get(i);String n=" "+(i+1);
            row.name().setContentDescription("Название в составе"+n);
            row.amount().setContentDescription("Съедено в составе"+n);
            row.unit().setContentDescription("Единица состава"+n);
        }
    }
    private static EditText field(Activity c,String hint,int len,boolean decimal){
        var f=new EditText(c);f.setSingleLine(true);f.setSaveEnabled(false);f.setHint(hint);f.setContentDescription(hint);
        f.setFilters(new InputFilter[]{new InputFilter.LengthFilter(len)});
        if(decimal)f.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return f;
    }
}
