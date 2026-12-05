package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.app.AlertDialog;
import android.widget.*;
import android.text.InputType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.wire.FactWire;

/** Synthetic historical record editor; input is observed/recorded data, never a treatment recommendation. */
final class HistoricalEditor {
    record Draft(Instant occurred,Replacement replacement){}
    interface Submit {void accept(Draft draft);}
    private record Line(FactCodec.MealLine original,EditText portion,EditText carbs,EditText protein,EditText fat,EditText kcal){}
    static String decimalText(BigDecimal n){return n==null?"":n.stripTrailingZeros().toPlainString();}
    static BigDecimal parse(String text,boolean required){
        String value=text.trim().replace(',','.');
        if(value.isEmpty()&&!required)return null;
        if(value.length()>64||!value.matches("[0-9]+(?:\\.[0-9]+)?"))throw new IllegalArgumentException("Введите корректное число");
        var n=new BigDecimal(value);
        if(n.scale()>16||n.precision()>48||(required&&n.signum()<=0))throw new IllegalArgumentException("Недопустимое значение");
        return n;
    }
    private static EditText field(Activity a,LinearLayout parent,String label,String value,boolean numeric){
        TextView name=new TextView(a);name.setText(label);parent.addView(name);
        EditText input=new EditText(a);input.setSingleLine(true);input.setContentDescription(label);
        input.setInputType(numeric?InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL:InputType.TYPE_CLASS_TEXT);
        input.setText(value);parent.addView(input);return input;
    }
    static AlertDialog show(Activity a,CorrectionDetailClient.Detail d,Submit submit){
        if(d.state()!=State.CONFIRMED)throw new IllegalArgumentException("Not editable");
        var body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(24,16,24,16);
        var warning=new TextView(a);warning.setText("Испытательный контур. Исправляются только сведения о прошлом событии. Пустое значение означает неизвестно, не ноль. При изменении порции явно проверьте все записанные питательные вещества. Расчёта дозы нет.");body.addView(warning);
        var time=field(a,body,"Время события UTC",d.envelope().occurred().toString(),false);
        List<Line> fields=new ArrayList<>();EditText units=null;
        if(d.envelope().payload() instanceof FactWire.MealData m){
            for(var row:m.meal().items()){
                var title=new TextView(a);title.setText(row.productId()+" · "+row.source()+" / "+row.version());body.addView(title);
                fields.add(new Line(row,field(a,body,"Порция "+row.unit(),decimalText(row.portion()),true),
                    field(a,body,"Записанные углеводы, г",decimalText(row.nutrients().carbsG()),true),
                    field(a,body,"Записанный белок, г",decimalText(row.nutrients().proteinG()),true),
                    field(a,body,"Записанный жир, г",decimalText(row.nutrients().fatG()),true),
                    field(a,body,"Записанная энергия, ккал",decimalText(row.nutrients().kcal()),true)));
            }
        }else if(d.envelope().payload() instanceof FactWire.InjectionData i){
            var title=new TextView(a);title.setText(i.injection().medicationId()+" · "+i.injection().insulinClass()+" · связь: "+
                (i.injection().mealFactId()==null?"нет":i.injection().mealFactId()));body.addView(title);
            units=field(a,body,"Фактически записанные единицы",decimalText(i.injection().recordedUnits()),true);
        }else throw new IllegalArgumentException("Unknown kind");
        EditText recordedUnits=units;var scroll=new ScrollView(a);scroll.addView(body);
        var dialog=new AlertDialog.Builder(a).setTitle("Исправить историческую запись").setView(scroll)
            .setNegativeButton("Отмена",null).setPositiveButton("Сохранить исправление",null).create();
        dialog.show();
        // Install synchronously before exposing the dialog to its caller; OnShow is dispatched asynchronously.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{
            try{
                Instant occurred=Instant.parse(time.getText().toString().trim());
                if(occurred.isAfter(Instant.now()))throw new IllegalArgumentException("Событие не может быть в будущем");
                Replacement replacement;
                if(d.envelope().payload() instanceof FactWire.MealData m){
                    List<FactCodec.MealLine> lines=new ArrayList<>();
                    for(var row:fields){
                        var x=row.original();
                        lines.add(new FactCodec.MealLine(x.rowId(),x.productId(),x.source(),x.version(),x.unit(),
                            parse(row.portion().getText().toString(),true),
                            new FactCodec.Nutrients(parse(row.carbs().getText().toString(),false),parse(row.protein().getText().toString(),false),
                                parse(row.fat().getText().toString(),false),parse(row.kcal().getText().toString(),false))));
                    }
                    replacement=new Meal(new FactCodec.Meal(lines,m.meal().planId()));
                }else{
                    var old=((FactWire.InjectionData)d.envelope().payload()).injection();
                    replacement=new Injection(new FactCodec.Injection(old.medicationId(),old.insulinClass(),
                        parse(recordedUnits.getText().toString(),true),old.mealFactId()));
                }
                submit.accept(new Draft(occurred,replacement));dialog.dismiss();
            }catch(RuntimeException e){Toast.makeText(a,"Проверьте введённые значения и время UTC",Toast.LENGTH_LONG).show();}
        });
        return dialog;
    }
}
