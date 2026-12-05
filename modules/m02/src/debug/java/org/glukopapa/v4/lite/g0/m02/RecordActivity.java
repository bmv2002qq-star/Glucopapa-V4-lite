package org.glukopapa.v4.lite.g0.m02;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.plate.PortionLedger;
import org.glukopapa.v4.lite.recording.RecordingActivity;
import org.glukopapa.v4.lite.wire.FactWire;

/** Synthetic manual portions, no external catalog or treatment computation. */
public final class RecordActivity extends RecordingActivity {
    private record Row(String id,Spinner unit,EditText quantity,EditText carbs,EditText protein,EditText fat,EditText kcal){}
    private final List<Row> rows=new ArrayList<>();
    @Override protected String owner(){return "M02";}
    @Override protected String title(){return "Моя тарелка — фактическая тестовая еда";}
    @Override protected void fields(){addRow();var b=new Button(this);b.setText("Добавить тестовый продукт");form.addView(b);b.setOnClickListener(v->{if(rows.size()<10)addRow();});}
    private void addRow(){
        var label=new TextView(this);label.setText("Тестовый продукт "+(rows.size()+1));form.addView(label);
        var unit=new Spinner(this);unit.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"G","ML"}));form.addView(unit);
        rows.add(new Row("synthetic-"+UUID.randomUUID(),unit,field("Фактическая порция","",true),
            field("Углеводы на 100 г/мл","",true),field("Белок на 100 г/мл","",true),
            field("Жир на 100 г/мл","",true),field("Ккал на 100 г/мл","",true)));
    }
    @Override protected FactWire.Payload payload(){
        var portions=new ArrayList<PortionLedger.Portion>();
        for(var row:rows){
            var unit=PortionLedger.Unit.valueOf(row.unit().getSelectedItem().toString());
            var product=new PortionLedger.Product(row.id(),"synthetic-manual-v1","synthetic-manual",unit,
                new PortionLedger.Nutrients(number(row.carbs(),false),number(row.protein(),false),number(row.fat(),false),number(row.kcal(),false)));
            portions.add(new PortionLedger.Portion(row.id(),product,unit,number(row.quantity(),true)));
        }
        var lines=new ArrayList<FactCodec.MealLine>();
        for(var x:PortionLedger.nutrition(portions).lines()){
            lines.add(new FactCodec.MealLine(x.rowId(),x.productId(),x.source(),x.productVersion(),FactCodec.Unit.valueOf(x.unit().name()),x.quantity(),
                new FactCodec.Nutrients(x.carbsG(),x.proteinG(),x.fatG(),x.kcal())));
        }
        var m=new FactCodec.Meal(lines,null);return new FactWire.MealData(m,m.totals());
    }
}
