package org.glukopapa.v4.lite.research.m04;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.research.cob.SyntheticResidual;
import static org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual.*;
import static org.glukopapa.v4.lite.research.cob.SyntheticCobContract.*;

/** Static, unitless fixture scenarios only. No patient or model inputs are accepted. */
public final class FixtureCobActivity extends Activity {
    private static final Instant NOW=Instant.parse("2000-01-01T00:00:00Z"), END=NOW.plusSeconds(8);
    private static final Cut CUT=new Cut("qa-cob-mobile","f".repeat(64),4,1,2,NOW,END,10,14);
    private static final ParameterPin PIN=new ParameterPin("fixture-curve","fixture-params",SyntheticResidual.Shape.RANGE);
    private static final SyntheticResidual.Curve CURVE=new SyntheticResidual.Curve(PIN.modelVersion(),PIN.shape(),
        List.of(new SyntheticResidual.Band(100_000,500_000),new SyntheticResidual.Band(0,0)));
    private static final Row INITIAL=new Row("fixture","row",1,13,BigDecimal.ONE,PIN.parameterVersion());
    private static final Reference BASE=reference(INITIAL,true);
    private static final Submission OFFER=new Submission(PIN,new Submitted(CUT,List.of(INITIAL)));
    private TextView output;

    private static Reference reference(Row row,boolean complete){return new Reference(PIN,new Expected(CUT,CURVE,List.of(row),complete));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var view=new LinearLayout(this);view.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        view.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=new TextView(this);title.setText("М04 · стенд COB");title.setTextSize(23);view.addView(title);
        var note=new TextView(this);note.setText("Только вымышленные данные. Остаток углеводов для лечения не рассчитывается.");view.addView(note);
        output=new TextView(this);output.setText("Выберите сценарий.");output.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        view.addView(output);
        add(view,"Согласованный снимок",()->render(read(capture(BASE,OFFER,NOW),BASE,NOW)));
        add(view,"Поправка записи",()->{
            var amended=new Row(INITIAL.factId(),INITIAL.rowId(),2,INITIAL.tick(),INITIAL.amount(),INITIAL.parameterVersion());
            render(read(capture(BASE,OFFER,NOW),reference(amended,true),NOW));
        });
        add(view,"Неполная история",()->render(evaluate(reference(INITIAL,false),OFFER,NOW)));
        add(view,"Истёк срок",()->render(read(capture(BASE,OFFER,NOW),BASE,END)));
        var scroll=new ScrollView(this);scroll.addView(view);setContentView(scroll);view.requestApplyInsets();
    }
    private void add(LinearLayout owner,String label,Runnable action){
        var b=new Button(this);b.setText(label);b.setOnClickListener(v->action.run());owner.addView(b);
    }
    private void render(Result r){
        output.setText(switch(r.meaning()){
            case POINT_FIXTURE,RANGE_FIXTURE -> "Синтетический снимок согласован.";
            case UNKNOWN -> "История неполная. Результат недоступен.";
            case INVALID -> "Прежний результат отклонён.";
            case STALE -> "Снимок устарел. Результат недоступен.";
        });
    }
}
