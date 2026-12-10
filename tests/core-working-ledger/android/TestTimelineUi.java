package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Launcher for the isolated emulator probe; reads only its own synthetic SQLite fixtures. */
public final class TestTimelineUi {
    public static final String TITLE="TEST M01 · Только вымышленные данные";
    static final String PROFILE="launcher-fixture";
    static final Instant START=Instant.parse("2040-01-01T12:00:00Z");
    static final Instant END=START.plusSeconds(90);
    private static final WorkingCgmStore.Source PIN=new WorkingCgmStore.Source("fixture.source",
        "fixture.data","a".repeat(64),10,"fixture-release-10","1".repeat(64));
    static final String MEAL_REQUEST="launcher-meal-v1", SHOT_REQUEST="launcher-shot-v1";
    private static final java.util.concurrent.Executor IO=Executors.newSingleThreadExecutor(task->{
        var thread=new Thread(task,"m01-synthetic-fixture");thread.setDaemon(true);return thread;
    });
    private final ScrollView scroll;
    private final WorkingJournalTimelineView timeline;
    private final Button toggle,correctionAction,cancelCorrection;
    private final TextView portion;
    private final Context fixture;
    private Pending pending;
    private boolean busy;
    private static boolean v2Registered;
    private boolean showCgm,disposed;
    private Snapshots snapshots;

    public TestTimelineUi(Context context,boolean showCgm){
        this.showCgm=showCgm;
        scroll=new ScrollView(context);
        var root=new LinearLayout(context);root.setOrientation(LinearLayout.VERTICAL);
        var margin=Math.round(16*context.getResources().getDisplayMetrics().density);
        root.setPadding(margin,margin,margin,margin);
        var headline=new TextView(context);headline.setText(TITLE);headline.setTextSize(20);
        root.addView(headline);
        toggle=new Button(context);root.addView(toggle);
        timeline=new WorkingJournalTimelineView(context);root.addView(timeline);
        portion=new TextView(context);root.addView(portion);
        correctionAction=new Button(context);root.addView(correctionAction);correctionAction.setEnabled(false);
        correctionAction.setText("Подготовить исправление порции");
        cancelCorrection=new Button(context);root.addView(cancelCorrection);cancelCorrection.setEnabled(false);
        cancelCorrection.setText("Отмена исправления");
        scroll.addView(root);
        toggle.setText("Загрузка испытательного журнала…");toggle.setEnabled(false);
        toggle.setOnClickListener(v->{if(snapshots!=null){this.showCgm=!this.showCgm;render();}});
        fixture=fixtureContext(context);
        correctionAction.setOnClickListener(v->{if(pending==null)prepareCorrection();else confirmCorrection();});
        cancelCorrection.setOnClickListener(v->{
            if(pending==null)return;
            var cancelled=pending;pending=null;
            cancelled.ticket().close();IO.execute(cancelled::close);
            render();
        });
        IO.execute(()->{
            Snapshots result;
            try{result=readFixture(fixture);}catch(RuntimeException unavailable){result=null;}
            final var ready=result;
            scroll.post(()->{
                if(disposed)return;
                if(ready==null){
                    toggle.setText("Испытательный журнал недоступен.");return;
                }
                snapshots=ready;
                render();toggle.setEnabled(true);
            });
        });
    }

    public View view(){return scroll;}
    public boolean showsCgm(){return showCgm;}

    public void dispose(){
        disposed=true;snapshots=null;
        if(pending!=null){var cancelled=pending;pending=null;cancelled.ticket().close();IO.execute(cancelled::close);}
    }

    private void render(){
        toggle.setText(showCgm?"Показать без допуска CGM":"Вернуть испытательный CGM");
        var result=showCgm?snapshots.allowed():snapshots.denied();
        var request=new WorkingCgmProjection.Request(PROFILE,showCgm?Optional.of(PIN):Optional.empty(),START,END);
        timeline.show(result,request);
        var meal=meal(result);
        var payload=((WorkingFactPayload.MealFact)meal.payload()).meal();
        var line=payload.items().stream().filter(r->r.rowId().equals("manual-row")).findFirst().orElseThrow();
        var label=payload.items().stream().filter(r->r.rowId().equals("catalog-row")).findFirst().orElseThrow();
        portion.setText((meal.amended()?"Исправленная пробная порция: ":"Пробная порция: ")
            +line.portion().toPlainString()+" г. Каталог (не итог): "+label.nutrients().carbsG().toPlainString()+" г углеводов.");
        correctionAction.setText(pending==null?(meal.amended()?"Порция уже исправлена":"Подготовить исправление порции")
            :"Подтвердить пробную порцию 2 г");
        correctionAction.setEnabled(!busy&&!meal.amended());
        cancelCorrection.setEnabled(!busy&&pending!=null);
    }

    private static WorkingJournalReader.Fact meal(WorkingJournalTimeline.Result timeline){
        return timeline.rows().stream().filter(r->r.lane()==WorkingJournalTimeline.Lane.CONFIRMED_MEAL)
            .findFirst().orElseThrow().fact().orElseThrow();
    }
    private record Pending(CoreFactLedger ledger,WorkingCorrectionWriter writer,WorkingCorrectionPreview.Ticket ticket)
            implements AutoCloseable {
        @Override public void close(){ticket.close();ledger.close();}
    }
    private void prepareCorrection(){
        if(busy||snapshots==null||meal(snapshots.denied()).amended())return;
        busy=true;render();
        var selected=meal(snapshots.denied());
        IO.execute(()->{
            Pending ready=null;
            var ledger=new CoreFactLedger(fixture);
            try{
                var preview=new WorkingCorrectionPreview(ledger,()->PROFILE,android.os.SystemClock::elapsedRealtime);
                var request=correctionRequest(selected.id());
                var prepared=preview.prepare(request,new CoreFactLedger.Head(0,2),0);
                if(prepared.status()==WorkingCorrectionPreview.Status.MATCHED_FOR_PREVIEW_ONLY)
                    ready=new Pending(ledger,new WorkingCorrectionWriter(ledger::getWritableDatabase,preview),prepared.ticket());
            }catch(RuntimeException unavailable){ /* Fail closed: no ticket or write. */ }
            if(ready==null)ledger.close();
            var prepared=ready;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                if(disposed){if(prepared!=null)IO.execute(prepared::close);return;}
                busy=false;pending=prepared;render();
                if(prepared==null)correctionAction.setText("Проверка исправления не пройдена");
            });
        });
    }
    private void confirmCorrection(){
        if(busy||pending==null)return;
        var selected=pending;pending=null;busy=true;render();
        IO.execute(()->{
            Snapshots ready=null;
            try(selected){
                var outcome=selected.writer().confirmed(selected.ticket());
                if(outcome.code()==WorkingCorrectionWriter.Code.SAVED)ready=readFixture(fixture);
            }catch(RuntimeException unavailable){ /* No new result is reported without a fresh verified snapshot. */ }
            var refreshed=ready;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                if(disposed)return;
                busy=false;
                if(refreshed==null){
                    correctionAction.setEnabled(false);toggle.setEnabled(false);
                    correctionAction.setText("Результат исправления не подтверждён. Откройте TEST заново.");
                    return;
                }
                snapshots=refreshed;render();
            });
        });
    }

    static CorrectionCodec.Request correctionRequest(String mealId){
        return new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,"test-amount-once",0),
            mealId,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.CONFIRMED,
            START.plusSeconds(60),START.plusSeconds(25),new CorrectionCodec.Meal(fixtureMeal(new BigDecimal("2"))));
    }
    private static FactCodec.Meal fixtureMeal(BigDecimal amount){
        return new FactCodec.Meal(List.of(
            new FactCodec.MealLine("catalog-row","fixture-catalog","USER_CATALOG:fixture","v1",FactCodec.Unit.G,
                BigDecimal.ONE,new FactCodec.Nutrients(new BigDecimal("3.25"),BigDecimal.ZERO,null,null)),
            new FactCodec.MealLine("manual-row","fixture-manual","manual","v1",FactCodec.Unit.G,amount,
                new FactCodec.Nutrients(null,null,null,null))),null);
    }

    private record Snapshots(WorkingJournalTimeline.Result allowed,WorkingJournalTimeline.Result denied){}

    private static Snapshots readFixture(Context fixture){
        try(var ledger=new CoreFactLedger(fixture);var cgm=new WorkingCgmStore(fixture)){
            ledger.initializeProfile(PROFILE);
            var writer=new ConfirmedFactWriter(ledger);
            var m02=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02);
            var m03=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M03);
            var mealTime=START.plusSeconds(25);
            var food=fixtureMeal(BigDecimal.ONE);
            var meal=writer.confirmMeal(m02,MEAL_REQUEST,mealTime,mealTime,food);
            if(meal.status()!=CoreFactLedger.Status.COMMITTED)throw new IllegalStateException("Synthetic meal receipt unavailable");
            var shotTime=START.plusSeconds(40);
            var shot=writer.confirmInjection(m03,SHOT_REQUEST,shotTime,shotTime,
                new FactCodec.Injection("fixture-medication",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
            if(shot.status()!=CoreFactLedger.Status.COMMITTED || ledger.head(PROFILE).revision()!=2)
                throw new IllegalStateException("Unexpected synthetic ledger head");
            var rows=new ArrayList<WorkingCgmStore.Sample>();
            int[] seconds={0,8,34,40,45,45,65,70};
            int[] values={108,108,126,126,126,144,126,126};
            for(int i=0;i<seconds.length;i++){
                var at=START.plusSeconds(seconds[i]).toEpochMilli();
                rows.add(new WorkingCgmStore.Sample("fixture-"+i,BigDecimal.valueOf(values[i]),WorkingCgmStore.Unit.MG_DL,at,at+500));
            }
            cgm.rememberBatch(PROFILE,PIN,rows);
            var query=new WorkingJournalReader.Query(START,END,1);
            var scope=new WorkingJournalReader.ReadScope(PROFILE,0);
            var reader=new WorkingJournalReader(ledger,new WorkingCorrectionJournalProjection(()->PROFILE));
            var allowed=WorkingJournalTimeline.read(reader,scope,query,cgm,Optional.of(PIN),END,
                Duration.ofSeconds(15),Duration.ofMinutes(2),16);
            var denied=WorkingJournalTimeline.read(reader,scope,query,cgm,Optional.empty(),END,
                Duration.ofSeconds(15),Duration.ofMinutes(2),16);
            var allowedFacts=allowed.rows().stream().filter(r->r.lane()!=WorkingJournalTimeline.Lane.LOCAL_CGM).toList();
            if(allowed.status()!=WorkingJournalTimeline.Status.OK || denied.status()!=WorkingJournalTimeline.Status.OK
                || !allowed.cgmStatus().equals(Optional.of(WorkingCgmProjection.Status.LOCAL_ROWS))
                || allowedFacts.size()!=2 || !allowedFacts.equals(denied.rows())
                || !allowed.foodTotals().equals(denied.foodTotals()))
                throw new IllegalStateException("Synthetic source modes have inconsistent facts");
            return new Snapshots(allowed,denied);
        }
    }

    /** Keep the launcher's two DB names separate even from other ledger-probe test fixtures. */
    static synchronized Context fixtureContext(Context supplied){
        var context=supplied.getApplicationContext();
        if(!"org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
            || (context.getApplicationInfo().flags & ApplicationInfo.FLAG_TEST_ONLY)==0
            || Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE))
            throw new SecurityException("Only the isolated Android 16 test probe may open fixtures");
        if(!v2Registered){
            CoreFactLedger.registerFreshFunctionalV2((c,db)->{
                try(var schema=c.getAssets().open(WorkingCorrectionMigration.ASSET)){
                    WorkingCorrectionMigration.apply(db,schema);
                }
            });
            v2Registered=true;
        }
        return new ContextWrapper(context){
            private String fixtureName(String name){
                if(CoreFactLedger.DB.equals(name))return "m01-launcher-facts-v2.db";
                if(WorkingCgmStore.DB.equals(name))return "m01-launcher-cgm-v1.db";
                throw new SecurityException("Unrecognized launcher fixture DB");
            }
            @Override public Context getApplicationContext(){return this;}
            @Override public java.io.File getDatabasePath(String name){return context.getDatabasePath(fixtureName(name));}
            @Override public SQLiteDatabase openOrCreateDatabase(String name,int mode,SQLiteDatabase.CursorFactory factory){
                return context.openOrCreateDatabase(fixtureName(name),mode,factory);
            }
            @Override public SQLiteDatabase openOrCreateDatabase(String name,int mode,SQLiteDatabase.CursorFactory factory,
                                                                 DatabaseErrorHandler errorHandler){
                return context.openOrCreateDatabase(fixtureName(name),mode,factory,errorHandler);
            }
            @Override public boolean deleteDatabase(String name){return context.deleteDatabase(fixtureName(name));}
        };
    }
}
