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
    private final Button toggle;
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
        scroll.addView(root);
        toggle.setText("Загрузка испытательного журнала…");toggle.setEnabled(false);
        toggle.setOnClickListener(v->{if(snapshots!=null){this.showCgm=!this.showCgm;render();}});
        var fixture=fixtureContext(context);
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

    public void dispose(){disposed=true;snapshots=null;}

    private void render(){
        toggle.setText(showCgm?"Показать без допуска CGM":"Вернуть испытательный CGM");
        var result=showCgm?snapshots.allowed():snapshots.denied();
        var request=new WorkingCgmProjection.Request(PROFILE,showCgm?Optional.of(PIN):Optional.empty(),START,END);
        timeline.show(result,request);
    }

    private record Snapshots(WorkingJournalTimeline.Result allowed,WorkingJournalTimeline.Result denied){}

    private static Snapshots readFixture(Context fixture){
        try(var ledger=new CoreFactLedger(fixture);var cgm=new WorkingCgmStore(fixture)){
            ledger.initializeProfile(PROFILE);
            var writer=new ConfirmedFactWriter(ledger);
            var m02=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02);
            var m03=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M03);
            var mealTime=START.plusSeconds(25);
            var food=new FactCodec.Meal(List.of(new FactCodec.MealLine("fixture-row","fixture-food","fixture","v1",
                FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(new BigDecimal("3.25"),BigDecimal.ZERO,null,null))),null);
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
            var reader=new WorkingJournalReader(ledger);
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
    static Context fixtureContext(Context supplied){
        var context=supplied.getApplicationContext();
        if(!"org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
            || (context.getApplicationInfo().flags & ApplicationInfo.FLAG_TEST_ONLY)==0
            || Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE))
            throw new SecurityException("Only the isolated Android 16 test probe may open fixtures");
        return new ContextWrapper(context){
            private String fixtureName(String name){
                if(CoreFactLedger.DB.equals(name))return "m01-launcher-facts-v1.db";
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
