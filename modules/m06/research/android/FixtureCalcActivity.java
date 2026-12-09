package org.glukopapa.v4.lite.research.m06;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import static org.glukopapa.v4.lite.research.m06.FixedCalcScenarios.Scenario;

import org.glukopapa.v4.lite.research.join.JoinedFixtureTest;
import org.glukopapa.v4.lite.research.join.JoinedFixtureTest.AndroidOutcome;

public final class FixtureCalcActivity extends Activity {
    private TextView result,reason,stamp;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT!=36||!"ranchu".equals(Build.HARDWARE)||!fixtureLaunch(getIntent())){
            finish();return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        body.setOnApplyWindowInsetsListener((v,win)->{
            var bars=win.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return win;
        });
        var title=text(body,"М06 · испытательный стенд");title.setTextSize(23);
        text(body,"Только вымышленные сценарии. Реальных данных и записи в журнал нет.");
        text(body,"Это проверка входов, не расчёт. Не для лечения.");
        result=text(body,"Выберите синтетический сценарий.");result.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        reason=text(body,"");
        stamp=text(body,"");
        add(body,"Согласованные входы",Scenario.MATCHED);
        var models=new Button(this);models.setText("Проверить испытательные модели COB и IOB");body.addView(models);
        models.setOnClickListener(v->showJoinedModels());
        var missing=new Button(this);missing.setText("Проверить пропуск входов");body.addView(missing);
        missing.setOnClickListener(v->{
            var report=FixedCalcScenarios.missingEach();
            if(report!=null){
                result.setText("Отказ: каждый из пяти входов обязателен.");
                reason.setText("Тарелка, CGM, настройки, COB и IOB. Нулём не заменяются.");
                showStamp(report);
            }else{
                result.setText("Проверка пропусков не пройдена.");
                reason.setText("");
                stamp.setText("");
            }
        });
        add(body,"Другая единица CGM",Scenario.WRONG_UNIT);
        add(body,"Другой снимок",Scenario.DIFFERENT_SNAPSHOT);
        add(body,"Повторное подтверждение",Scenario.REUSED_EVIDENCE);
        add(body,"Истёк срок входов",Scenario.EXPIRED);
        add(body,"Неизвестные углеводы в порции",Scenario.MEAL_CARBS_UNKNOWN);
        add(body,"Устаревшее показание CGM",Scenario.CGM_SAMPLE_STALE);
        add(body,"Полная история без модели IOB",Scenario.IOB_HISTORY_ONLY);
        add(body,"Неполная история инъекций",Scenario.IOB_HISTORY_INCOMPLETE);
        add(body,"Условный диапазон COB",Scenario.COB_UNITLESS);
        add(body,"Неполная история для COB",Scenario.COB_NO_COVERAGE);
        add(body,"Предыдущая версия настроек",Scenario.SETTINGS_PREVIOUS_VERSION);
        add(body,"Черновик настроек",Scenario.SETTINGS_DRAFT);
        var scroll=new ScrollView(this);scroll.addView(body);setContentView(scroll);body.requestApplyInsets();
    }
    private void showJoinedModels(){
        boolean passed=JoinedFixtureTest.fixedAndroidCase(AndroidOutcome.MATCHED_METADATA_ONLY)==AndroidOutcome.MATCHED_METADATA_ONLY
            && JoinedFixtureTest.fixedAndroidCase(AndroidOutcome.COB_COVERAGE_ABSENT)==AndroidOutcome.COB_COVERAGE_ABSENT
            && JoinedFixtureTest.fixedAndroidCase(AndroidOutcome.IOB_COVERAGE_ABSENT)==AndroidOutcome.IOB_COVERAGE_ABSENT
            && JoinedFixtureTest.fixedAndroidCase(AndroidOutcome.DIFFERENT_CUT)==AndroidOutcome.DIFFERENT_CUT;
        result.setText(passed?"COB и IOB проверены только на вымышленных данных.":"Проверка испытательных моделей не пройдена.");
        reason.setText(passed?"Неполные и разные снимки отклонены. Числа не переданы в M06.":"");
        stamp.setText(passed?"M06-JOIN-v1 · только метаданные · не для лечения":"");
    }
    private static boolean fixtureLaunch(Intent intent){
        if(intent==null||!Intent.ACTION_MAIN.equals(intent.getAction())||intent.getData()!=null
            ||intent.getClipData()!=null||intent.getSelector()!=null
            ||(intent.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                |Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))!=0)return false;
        try{
            var extras=intent.getExtras();
            return extras==null||extras.isEmpty();
        }catch(RuntimeException invalid){return false;}
    }
    private TextView text(LinearLayout parent,String caption){
        var text=new TextView(this);text.setText(caption);parent.addView(text);return text;
    }
    private void add(LinearLayout parent,String caption,Scenario scenario){
        var button=new Button(this);button.setText(caption);parent.addView(button);
        button.setOnClickListener(v->render(FixedCalcScenarios.run(scenario)));
    }
    private void showStamp(FixedCalcScenarios.Report report){
        stamp.setText(report.version()+" · "+report.scenarioId()+" · опорный снимок "+report.inputRevision()+" · настройки "+report.settingsRevision());
    }
    private void render(FixedCalcScenarios.Report report){
        showStamp(report);
        var outcome=report.outcome();
        result.setText(switch(outcome.status()){
            case FIXTURE_INPUTS_MATCH -> "Входы согласованы только в стенде.";
            case UNKNOWN -> "Недостаточно подтверждённых входов.";
            case REFUSED -> "Набор отклонён.";
            case STALE -> "Снимок устарел.";
        });
        reason.setText(switch(outcome.reason()){
            case NO_ENGINE -> "Испытательное ядро не подключено. Числа нет.";
            case MISSING -> switch(report.scenarioId()){
                case "MEAL_CARBS_UNKNOWN" -> "Углеводы одной порции неизвестны. Частичная сумма не считается итогом.";
                case "COB_NO_COVERAGE" -> "История еды неполная. COB недоступен.";
                case "SETTINGS_PREVIOUS_VERSION" -> "Версия настроек не совпадает со снимком.";
                case "SETTINGS_DRAFT" -> "Черновик настроек не считается действующим.";
                case "CGM_SAMPLE_STALE" -> "Показание CGM слишком старое для этого испытания.";
                default -> report.iobReason()==null ? "Не хватает входа. Нулём не заменяется." : switch(report.iobReason()){
                    case MODEL_UNAVAILABLE -> "История полная, но модели IOB нет. Нулём не заменяется.";
                    case HISTORY_UNAVAILABLE -> "История инъекций неполная. IOB недоступен.";
                    default -> "История инъекций не прошла проверку. IOB недоступен.";
                };
            };
            case UNIT -> report.scenarioId().equals("COB_UNITLESS")
                ? "Условный диапазон COB не принимается за граммы углеводов."
                : "Единицы не совпадают. Пересчёт не выполнялся.";
            case SNAPSHOT -> "Входы относятся к разным снимкам.";
            case EXPIRED -> "Срок синтетического сценария истёк.";
            case DUPLICATE -> "Роль входа повторяется.";
            case SCOPE -> "Допустим только синтетический сценарий.";
            case EVIDENCE -> report.scenarioId().equals("REUSED_EVIDENCE")
                ?"Одно подтверждение нельзя использовать для разных входов."
                :"Происхождение входа не подтверждено.";
            case SHAPE -> "Форма результата модели не совпадает.";
        });
    }
}
