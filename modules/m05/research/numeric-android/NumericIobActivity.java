package org.glukopapa.v4.lite.research.iobnumeric;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory.Head;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory.Kind;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory.Scope;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory.Stamp;
import org.glukopapa.v4.lite.research.iob.SyntheticHistory.State;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;
import static org.glukopapa.v4.lite.research.iobnumeric.FixtureIob.*;

/** Only fixed reference rows on disposable Android 16. No IPC, user input, storage, or dose output. */
public final class NumericIobActivity extends Activity {
    private static final Instant NOW=Instant.parse("2000-01-01T00:00:00Z");
    // Exact fractional test vector from tests/m05-openaps-reference/vectors.csv.
    private static final Parameters PARAMETERS=new Parameters("qa-iob-point",300,50);
    private static final Instant FIXTURE_AT=NOW.minusMillis(2_962_500);
    private static final Cut CUT=new Cut(new Stamp(Scope.SYNTHETIC,"qa-iob-reference",1,3,1,
        NOW.minusSeconds(300*60),NOW),"f".repeat(64),MODEL,PARAMETERS.version(),NOW.plusSeconds(30));
    private static final List<Head> RAPID=List.of(new Head("reference",1,3,FIXTURE_AT,FIXTURE_AT,
        Kind.RAPID,State.CONFIRMED,MODEL,UNIT,BigDecimal.ONE));
    private static final List<Head> BASAL=List.of(new Head("basal-control",1,3,FIXTURE_AT,FIXTURE_AT,
        Kind.BASAL,State.CONFIRMED,MODEL,"ignored",null));

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT!=36||!"ranchu".equals(Build.HARDWARE)){finish();return;}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(14+bars.left,14+bars.top,14+bars.right,14+bars.bottom);return i;
        });
        var title=new TextView(this);title.setText("М05 · численный тест IOB");title.setTextSize(21);panel.addView(title);
        var note=new TextView(this);note.setText("Вымышленный эталон. Не использовать для лечения.");panel.addView(note);
        var out=new TextView(this);out.setText("Выберите испытание.");
        out.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(out);
        add(panel,"Проверить эталон",()->show(out,RAPID,true));
        add(panel,"Только базальная запись",()->show(out,BASAL,true));
        add(panel,"Неполная история",()->show(out,RAPID,false));
        setContentView(panel);panel.requestApplyInsets();
    }

    private void add(LinearLayout panel,String label,Runnable handler){
        var b=new Button(this);b.setText(label);b.setOnClickListener(v->handler.run());panel.addView(b);
    }
    private static void show(TextView out,List<Head> rows,boolean complete){
        var result=estimate(new Pin(new Pinned(CUT,complete,rows),PARAMETERS),new Offered(CUT,complete,rows),NOW);
        if(result.reason()==Reason.INCOMPLETE){out.setText("Результат недоступен: история не подтверждена.");return;}
        if(result.status()!=Status.ESTIMATE||result.remaining()==null||!UNIT.equals(result.unit())){
            out.setText("Результат недоступен.");return;
        }
        out.setText(String.format(Locale.forLanguageTag("ru"),"IOB: %.6f условных единиц",result.remaining()));
    }
}
