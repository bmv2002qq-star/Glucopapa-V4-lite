package org.glukopapa.v4.lite.research.cobnumeric;

import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import static org.glukopapa.v4.lite.research.cobnumeric.FixtureCob.*;

/** Emulator only, no external input. This fixed row is present in both independent reference datasets. */
public final class NumericCobActivity extends Activity {
    private static final Instant NOW=Instant.parse("2000-01-01T00:00:00Z");
    private static final Snapshot SNAP=new Snapshot(Scope.FIXTURE,"qa-cob-reference",1,1,1,
        "f".repeat(64),NOW,NOW.plusSeconds(30));
    // Independent Gamma/Loop CSV row (17.5, 33.75, 25.3125); duration bounds collapse to an exact point.
    private static final List<Meal> ROWS=List.of(new Meal("reference-row","reference-event",1,
        NOW.minusMillis(1_518_750),Unit.FIXTURE_GRAMS,17.5,new DurationRange(33.75,33.75,33.75,"qa-point-v1")));
    private static final String UNAVAILABLE="Результат недоступен: история не подтверждена.";

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT!=36||!"ranchu".equals(Build.HARDWARE)){finish();return;}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(14+bars.left,14+bars.top,14+bars.right,14+bars.bottom);return i;
        });
        var title=new TextView(this);title.setText("М04 · численный тест COB");title.setTextSize(21);panel.addView(title);
        var note=new TextView(this);note.setText("Вымышленный эталон. Не использовать для лечения.");panel.addView(note);
        var output=new TextView(this);output.setText("Выберите испытание.");
        output.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(output);
        add(panel,"Проверить Gamma",()->show(output,CobCurves.Model.GAMMA,true));
        add(panel,"Проверить Loop",()->show(output,CobCurves.Model.LOOP_STATIC,true));
        add(panel,"Неполная история",()->show(output,CobCurves.Model.GAMMA,false));
        setContentView(panel);panel.requestApplyInsets();
    }

    private void add(LinearLayout panel,String label,Runnable action){
        var button=new Button(this);button.setText(label);button.setOnClickListener(v->action.run());panel.addView(button);
    }
    private static void show(TextView output,CobCurves.Model model,boolean covered){
        var result=assess(new Evidence(SNAP,covered,ROWS,model),new Offered(SNAP,ROWS),NOW);
        if(result.reason()==Reason.INCOMPLETE){output.setText(UNAVAILABLE);return;}
        if(result.reason()!=Reason.VERIFIED_SYNTHETIC||result.remaining()==null
            ||result.unit()!=Unit.FIXTURE_GRAMS){output.setText("Результат недоступен.");return;}
        output.setText(String.format(Locale.forLanguageTag("ru"),"%s: %.4f условных г",
            model==CobCurves.Model.GAMMA?"Gamma":"Loop",result.remaining().center()));
    }
}
