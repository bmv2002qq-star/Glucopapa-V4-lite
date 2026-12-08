package org.glukopapa.v4.lite.research.m05;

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
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.*;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;
import static org.glukopapa.v4.lite.research.iob.SyntheticIobContract.*;

/** Fixed history only. No clinical inputs, model or inter-process transport. */
public final class FixtureIobActivity extends Activity {
    private static final Instant NOW=Instant.parse("2000-01-01T00:00:00Z"),END=NOW.plusSeconds(8);
    private static final ModelPin MODEL=new ModelPin("fixture-history","fixture-params");
    private static final Cut CUT=new Cut(new Stamp(Scope.SYNTHETIC,"qa-iob-mobile",1,4,2,NOW.minusSeconds(30),NOW),
        "d".repeat(64),MODEL.version(),MODEL.parameters(),END);
    private static final Head RAPID=new Head("invented-fast",1,2,NOW.minusSeconds(8),NOW.minusSeconds(7),
        Kind.RAPID,State.CONFIRMED,MODEL.version(),"fixture-q",BigDecimal.ONE);
    private static final Head BASAL=new Head("invented-basal",1,3,NOW.minusSeconds(9),NOW.minusSeconds(8),
        Kind.BASAL,State.CONFIRMED,null,null,null);
    private static final Pinned BASE=new Pinned(CUT,true,List.of(RAPID,BASAL));
    private static final Offered OFFER=new Offered(CUT,true,List.of(RAPID,BASAL));
    private TextView output;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var view=new LinearLayout(this);view.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        view.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        var title=new TextView(this);title.setText("М05 · стенд IOB");title.setTextSize(23);view.addView(title);
        var note=new TextView(this);note.setText("Только вымышленные записи. Активный инсулин не рассчитывается.");view.addView(note);
        output=new TextView(this);output.setText("Выберите сценарий.");output.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);view.addView(output);
        add(view,"Полная история",()->render(assess(MODEL,BASE,OFFER,NOW)));
        add(view,"Только базальная запись",()->{
            var known=new Pinned(CUT,true,List.of(BASAL));
            var incoming=new Offered(CUT,true,List.of(BASAL));
            var classification=admit(known,incoming,NOW);
            if(classification.basal()!=BasalDisposition.EXCLUDED_FROM_RAPID||!classification.heads().isEmpty()){
                output.setText("Проверка базальной записи не пройдена.");return;
            }
            var status=assess(MODEL,known,incoming,NOW);
            if(status.reason()!=Reason.NO_APPROVED_MODEL){
                output.setText("Проверка базальной записи не пройдена.");return;
            }
            output.setText("Базальная запись не входит в быстрый учёт. IOB недоступен.");
        });
        add(view,"Неполная история",()->render(assess(MODEL,BASE,new Offered(CUT,false,List.of(RAPID)),NOW)));
        add(view,"Аннулирование записи",()->{
            var voided=new Head(RAPID.id(),2,4,RAPID.occurred(),RAPID.confirmed(),Kind.RAPID,State.VOIDED,null,null,null);
            render(read(capture(MODEL,BASE,OFFER,NOW),MODEL,new Pinned(CUT,true,List.of(voided,BASAL)),NOW));
        });
        add(view,"Истёк срок",()->render(read(capture(MODEL,BASE,OFFER,NOW),MODEL,BASE,END)));
        var scroll=new ScrollView(this);scroll.addView(view);setContentView(scroll);view.requestApplyInsets();
    }
    private void add(LinearLayout owner,String label,Runnable action){
        var b=new Button(this);b.setText(label);b.setOnClickListener(v->action.run());owner.addView(b);
    }
    private void render(Availability r){
        output.setText(switch(r.reason()){
            case NO_APPROVED_MODEL -> "История подтверждена только в стенде. IOB недоступен.";
            case INCOMPLETE_HISTORY -> "История неполная. IOB недоступен.";
            case SNAPSHOT_MISMATCH -> "Прежний результат отклонён.";
            case STALE_HISTORY -> "Снимок устарел. IOB недоступен.";
            default -> "Входные данные отклонены.";
        });
    }
}
