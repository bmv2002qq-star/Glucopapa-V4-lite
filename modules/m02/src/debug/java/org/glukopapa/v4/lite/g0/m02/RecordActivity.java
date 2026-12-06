package org.glukopapa.v4.lite.g0.m02;
import android.widget.*;
import android.text.*;
import android.os.Bundle;
import java.util.*;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.plate.PortionLedger;
import org.glukopapa.v4.lite.recording.RecordingActivity;
import org.glukopapa.v4.lite.wire.FactWire;

/** TEST-only editable portions; no prefilled nutrition database or treatment calculation. */
public final class RecordActivity extends RecordingActivity {
    private record Row(String id,LinearLayout panel,TextView heading,EditText name,EditText source,
        Spinner unit,EditText quantity,EditText carbs,EditText protein,EditText fat,EditText kcal,
        Button up,Button down,Button remove){}
    private final List<Row> rows=new ArrayList<>();
    private LinearLayout items;
    private TextView preview;
    private Button add;
    private boolean corruptDraft;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        time.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        if(state!=null&&state.containsKey("plateDraft"))restoreDraft(state.getBundle("plateDraft"));
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putBundle("plateDraft",saveDraft());
    }
    Bundle saveDraft(){
        var out=new Bundle();out.putString("time",time.getText().toString());
        out.putBoolean("corrupt",corruptDraft);
        var saved=new ArrayList<Bundle>();
        for(var row:rows){
            var b=new Bundle();b.putString("id",row.id());b.putInt("unit",row.unit().getSelectedItemPosition());
            b.putStringArray("fields",new String[]{row.name().getText().toString(),row.source().getText().toString(),
                row.quantity().getText().toString(),row.carbs().getText().toString(),row.protein().getText().toString(),
                row.fat().getText().toString(),row.kcal().getText().toString()});
            saved.add(b);
        }
        out.putParcelableArrayList("rows",saved);return out;
    }
    void restoreDraft(Bundle state){
        try{
            if(state==null||state.getBoolean("corrupt",false)||!state.keySet().equals(Set.of("time","corrupt","rows")))
                throw new IllegalArgumentException("Draft");
            String when=state.getString("time");
            var saved=state.getParcelableArrayList("rows",Bundle.class);
            if(when==null||when.length()>40||saved==null||saved.isEmpty()||saved.size()>10)throw new IllegalArgumentException("Draft size");
            var ids=new HashSet<String>();
            for(var b:saved){
                if(b==null||!b.keySet().equals(Set.of("id","unit","fields")))throw new IllegalArgumentException("Row");
                String id=b.getString("id");int unit=b.getInt("unit",-1);String[] v=b.getStringArray("fields");
                if(id==null||!id.matches("synthetic-[a-f0-9-]{36}")||!ids.add(id)||unit<0||unit>1||v==null||v.length!=7)
                    throw new IllegalArgumentException("Row shape");
                for(int j=0;j<v.length;j++)if(v[j]==null||v[j].length()>(j<2?100:20))throw new IllegalArgumentException("Field size");
            }
            rows.clear();items.removeAllViews();time.setText(when);
            for(var b:saved){
                addRow(b.getString("id"));
                var row=rows.get(rows.size()-1);row.unit().setSelection(b.getInt("unit"));
                var f=new EditText[]{row.name(),row.source(),row.quantity(),row.carbs(),row.protein(),row.fat(),row.kcal()};
                var values=b.getStringArray("fields");
                for(int j=0;j<f.length;j++)f[j].setText(values[j]);
            }
            corruptDraft=false;renderRows();
        }catch(RuntimeException ex){
            corruptDraft=true;
            preview.setText("Черновик не восстановлен. Закройте форму и проверьте журнал.");
        }
    }
    @Override protected String owner(){return "M02";}
    @Override protected String title(){return "Моя тарелка — фактическая тестовая еда";}
    @Override protected void fields(){
        items=new LinearLayout(this);items.setOrientation(LinearLayout.VERTICAL);form.addView(items);
        add=button(form,"Добавить тестовый продукт",()->{if(rows.size()<10)addRow();});
        button(form,"Рассчитать пищевую ценность",this::calculate);
        preview=new TextView(this);preview.setTag("plate-preview");form.addView(preview);
        addRow();
    }
    private Button button(LinearLayout parent,String title,Runnable click){
        var b=new Button(this);b.setText(title);b.setOnClickListener(v->click.run());parent.addView(b);return b;
    }
    private void invalidatePreview(){if(preview!=null)preview.setText("Пищевые итоги не рассчитаны");}
    private EditText input(LinearLayout parent,String label,String value,boolean numeric){
        var t=new TextView(this);t.setText(label);parent.addView(t);
        var e=new EditText(this);e.setContentDescription(label);e.setSingleLine(true);e.setText(value);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(numeric?20:100)});
        if(numeric)e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence x,int start,int count,int after){}
            public void onTextChanged(CharSequence x,int start,int before,int count){invalidatePreview();}
            public void afterTextChanged(Editable x){}
        });
        parent.addView(e);return e;
    }
    private void addRow(){addRow("synthetic-"+UUID.randomUUID());}
    private void addRow(String id){
        if(rows.size()>=10)return;
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(0,12,0,12);
        var label=new TextView(this);panel.addView(label);
        var name=input(panel,"Название тестового продукта","Тестовый продукт",false);
        var source=input(panel,"Источник введённых данных","Ручной ввод",false);
        var unit=new Spinner(this);unit.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"G","ML"}));panel.addView(unit);
        unit.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> p,android.view.View v,int i,long id){invalidatePreview();}
            public void onNothingSelected(android.widget.AdapterView<?> p){invalidatePreview();}
        });
        var q=input(panel,"Фактическая порция","",true);
        var c=input(panel,"Углеводы на 100 г/мл","",true);
        var p=input(panel,"Белок на 100 г/мл","",true);
        var f=input(panel,"Жир на 100 г/мл","",true);
        var k=input(panel,"Ккал на 100 г/мл","",true);
        var controls=new LinearLayout(this);panel.addView(controls);
        var up=button(controls,"Выше",()->move(id,-1));var down=button(controls,"Ниже",()->move(id,1));
        var remove=button(controls,"Удалить",()->remove(id));
        panel.setTag(id);
        rows.add(new Row(id,panel,label,name,source,unit,q,c,p,f,k,up,down,remove));renderRows();
    }
    private int index(String id){for(int i=0;i<rows.size();i++)if(rows.get(i).id().equals(id))return i;return -1;}
    private void move(String id,int direction){
        int i=index(id),j=i+direction;if(i<0||j<0||j>=rows.size())return;
        Collections.swap(rows,i,j);renderRows();
    }
    private void remove(String id){
        int i=index(id);if(i<0||rows.size()==1)return;rows.remove(i);renderRows();
    }
    private void renderRows(){
        items.removeAllViews();
        for(int i=0;i<rows.size();i++){
            var r=rows.get(i);r.heading().setText("Тестовый продукт "+(i+1));
            r.up().setEnabled(i>0);r.down().setEnabled(i+1<rows.size());r.remove().setEnabled(rows.size()>1);
            items.addView(r.panel());
        }
        add.setEnabled(rows.size()<10);invalidatePreview();
    }
    private static String label(EditText e,int max){
        String v=e.getText().toString().strip();
        if(v.isEmpty()||v.length()>max||v.codePoints().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Product label");
        return v;
    }
    // The TEST boundary accepts only synthetic IDs, never arbitrary free text.
    // This digest binds the manually declared labels, not verified nutrient provenance.
    static String manualSourceId(String name,String source){
        try{
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            digest.update("GP4:MANUAL_LABEL:1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            digest.update((byte)0);
            digest.update(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            digest.update((byte)0);
            digest.update(source.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "synthetic-manual-"+java.util.HexFormat.of().formatHex(digest.digest());
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private List<PortionLedger.Portion> portions(){
        if(corruptDraft)throw new IllegalStateException("Invalid restored draft");
        var portions=new ArrayList<PortionLedger.Portion>();
        for(var row:rows){
            var unit=PortionLedger.Unit.valueOf(row.unit().getSelectedItem().toString());
            String name=label(row.name(),80),source=label(row.source(),100);
            // Explicitly declared source text; not a verified catalog identifier.
            var product=new PortionLedger.Product(row.id(),"synthetic-manual-v1",manualSourceId(name,source),unit,
                new PortionLedger.Nutrients(number(row.carbs(),false),number(row.protein(),false),number(row.fat(),false),number(row.kcal(),false)));
            portions.add(new PortionLedger.Portion(row.id(),product,unit,number(row.quantity(),true)));
        }
        return List.copyOf(portions);
    }
    private static String total(PortionLedger.Subtotal s,String unit){
        String known=s.knownSum()==null?"нет известных значений":s.knownSum().stripTrailingZeros().toPlainString()+" "+unit;
        return s.unknownCount()==0?known:"неполные данные ("+known+"; неизвестных: "+s.unknownCount()+")";
    }
    private void calculate(){
        try{
            var n=PortionLedger.nutrition(portions());
            preview.setText("Позиции: "+n.lines().size()+"\nУглеводы: "+total(n.carbsG(),"г")+"\nБелки: "+total(n.proteinG(),"г")+
                "\nЖиры: "+total(n.fatG(),"г")+"\nЭнергия: "+total(n.kcal(),"ккал")+"\nТолько введённые тестовые значения. Не расчёт дозы.");
        }catch(RuntimeException e){preview.setText("Проверьте порции и состав. Итоги недоступны.");}
    }
    @Override protected FactWire.Payload payload(){
        var lines=new ArrayList<FactCodec.MealLine>();
        for(var x:PortionLedger.nutrition(portions()).lines()){
            lines.add(new FactCodec.MealLine(x.rowId(),x.productId(),x.source(),x.productVersion(),FactCodec.Unit.valueOf(x.unit().name()),x.quantity(),
                new FactCodec.Nutrients(x.carbsG(),x.proteinG(),x.fatG(),x.kcal())));
        }
        var m=new FactCodec.Meal(lines,null);return new FactWire.MealData(m,m.totals());
    }
}
