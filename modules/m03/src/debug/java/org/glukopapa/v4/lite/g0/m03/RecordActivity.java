package org.glukopapa.v4.lite.g0.m03;
import android.widget.*;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.recording.RecordingActivity;
import org.glukopapa.v4.lite.wire.FactWire;

/** Reports a previously performed synthetic event, never a dose recommendation. */
public final class RecordActivity extends RecordingActivity {
    private Spinner category;
    private EditText units,link;
    @Override protected String owner(){return "M03";}
    @Override protected String title(){return "Инсулин — историческая тестовая запись";}
    @Override protected void fields(){
        var label=new TextView(this);label.setText("Класс тестовой записи");form.addView(label);
        category=new Spinner(this);category.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"RAPID","BASAL"}));form.addView(category);
        units=field("Фактически записанное количество","",true);link=field("Явный ID тестовой еды (необязательно)","",false);
    }
    @Override protected FactWire.Payload payload(){
        String id=link.getText().toString().strip();
        if(!id.isEmpty()&&!id.matches("synthetic-[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException("Link");
        var cls=FactCodec.InsulinClass.valueOf(category.getSelectedItem().toString());
        return new FactWire.InjectionData(new FactCodec.Injection("synthetic-med-"+cls.name(),cls,number(units,true),id.isEmpty()?null:id));
    }
}
