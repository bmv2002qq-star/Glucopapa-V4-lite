package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.PatternMatcher;
import android.os.SystemClock;
import android.view.WindowManager;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.XdripHttpReader;
import org.glukopapa.v4.lite.cgm.XdripSgvAdapter;
import org.glukopapa.v4.lite.source.AndroidDisplayStatus;
import org.glukopapa.v4.lite.source.DisplaySourceStatus;
import org.glukopapa.v4.lite.source.XdripDisplayContract;

/** Explicit technical preview stays on this screen; this never connects a history feed. */
public final class WorkSourceStatusActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new SynchronousQueue<>());
    private static final long RECENT_STATUS_MS=20_000;
    private static final Duration SOURCE_MAX_AGE=Duration.ofMinutes(10);
    private static final String EXPIRED="Проверка устарела. Проверьте источник снова.";
    static final String SETTINGS_STATUS_ONLY="org.glukopapa.v4.lite.core.CGM_SETTINGS_STATUS_ONLY";
    private boolean statusOnlyForHome,settingsStatusOnly;
    private DisplaySourceStatus.State homeStatus;
    private long homeStatusAt, homeStatusUntil;
    private Button carryStatus;
    private static final String INITIAL="Проверка ещё не выполнена.";
    private static final String SOURCE_CHANGED="Пакет xDrip изменился. Проверьте источник снова.";
    private boolean visible;
    private boolean observingSource;
    private boolean observingClock;
    private final BroadcastReceiver sourcePackageChange=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(!visible || !observingSource || isFinishing() || isDestroyed() || intent.getData()==null
                || !XdripDisplayContract.DEFAULT_PACKAGE.equals(intent.getData().getSchemeSpecificPart()))return;
            stopLegacy();
            forgetResult();
            result.setText(versionOnly!=null ? "Пакет xDrip изменился. Уточните код версии снова." : SOURCE_CHANGED);
        }
    };
    private final BroadcastReceiver clockChange=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            String action=intent.getAction();
            if(!visible || !observingClock || isFinishing() || isDestroyed()
                || (!Intent.ACTION_TIME_CHANGED.equals(action) && !Intent.ACTION_TIMEZONE_CHANGED.equals(action))
                || (!legacyPolling && current==null && !main.hasCallbacks(expireRecent)
                    && (plotPeriod==null || plotPeriod.getVisibility()!=android.view.View.VISIBLE)))return;
            stopLegacy();
            forgetResult();
            result.setText("Время устройства изменилось. Проверьте источник снова.");
        }
    };
    private CancellationSignal current;
    private Runnable deadline;
    private final Runnable expireRecent=()->expireRecent();
    private TextView result;
    private Button check;
    private Button preview;
    private Button versionOnly;
    private Button legacy;
    private Button legacyAuto,sourceModeButton;
    private AtomicFile sourceModeSettings;
    private enum SourceMode {
        AUTO('A',"авто (веб-служба → ContentProvider)"),
        WEB('W',"только веб-служба"), PROVIDER('P',"только ContentProvider");
        final int token;final String label;
        SourceMode(int token,String label){this.token=token;this.label=label;}
        SourceMode next(){return switch(this){case AUTO -> WEB;case WEB -> PROVIDER;case PROVIDER -> AUTO;};}
    }
    private SourceMode sourceMode;
    private Button legacyHistory,saveWebHistory,openWebPlot,plotPeriod;
    private WorkWebHistoryArchive.Period webPeriod=WorkWebHistoryArchive.Period.DAY;
    private WorkWebHistoryPlot webPlot;
    private record StagedHistory(long epoch,XdripSgvAdapter.HistoryReview review){}
    private StagedHistory stagedHistory;
    private boolean legacyPolling;
    private Button autoOpen;
    private AtomicFile autoOpenSettings;
    private boolean startOnOpen,autoOpenPending;
    private record LegacySeen(Instant measured,java.math.BigDecimal mgDl){}
    private LegacySeen lastLegacy;
    private final Runnable legacyTick=new Runnable(){
        @Override public void run(){
            if(!legacyPolling || !visible || !hasWindowFocus() || isFinishing() || isDestroyed())return;
            if(current==null)beginLegacy(true);
            main.postDelayed(this,15_000);
        }
    };
    private Button viewZone,viewUnits;
    private volatile boolean displayMmol;
    private record TimeView(long revision,boolean utc){}
    private static final Object VIEW_ZONE_LOCK=new Object();
    private static final TimeView DEFAULT_VIEW_ZONE=new TimeView(0,false);
    private AtomicFile viewSettings,unitSettings;
    private TimeView timeView=DEFAULT_VIEW_ZONE;

    private TimeView loadTimeView(){
        synchronized(VIEW_ZONE_LOCK){
            try(var in=viewSettings.openRead()){
                byte[] bytes=in.readNBytes(30);
                if(bytes.length>=30)return null;
                String raw=new String(bytes,StandardCharsets.US_ASCII);
                if(!raw.matches("v1:[1-9][0-9]{0,18}:(UTC|LOCAL)"))return null;
                var fields=raw.split(":");
                return new TimeView(Long.parseLong(fields[1]),fields[2].equals("UTC"));
            }catch(FileNotFoundException absent){
                return viewSettings.getBaseFile().exists()?null:DEFAULT_VIEW_ZONE;
            }catch(IOException|IllegalArgumentException damaged){return null;}
        }
    }
    private boolean saveTimeView(TimeView next){
        FileOutputStream out=null;
        try{
            out=viewSettings.startWrite();
            byte[] bytes=("v1:"+next.revision()+":"+(next.utc()?"UTC":"LOCAL")).getBytes(StandardCharsets.US_ASCII);
            out.write(bytes);
            out.getFD().sync();
            viewSettings.finishWrite(out);
            return next.equals(loadTimeView());
        }catch(IOException|RuntimeException failed){
            if(out!=null)viewSettings.failWrite(out);
            return false;
        }
    }
    private void showTimeView(){
        viewZone.setEnabled(timeView!=null);
        viewZone.setText(timeView==null?"Настройка времени недоступна."
            :"Время: "+(timeView.utc()?"UTC":"местное")+" · ревизия "+timeView.revision());
    }
    private void switchTimeView(){
        if(!visible || !hasWindowFocus() || legacyPolling || current!=null || !new WorkingOwnerState(this).ready())return;
        synchronized(VIEW_ZONE_LOCK){
            var stored=loadTimeView();
            if(stored!=null && stored.equals(timeView) && stored.revision()<Long.MAX_VALUE){
                var next=new TimeView(stored.revision()+1,!stored.utc());
                if(!saveTimeView(next)){
                    forgetResult();result.setText("Не удалось сохранить настройку времени.");return;
                }
                stored=next;
            }
            if(!java.util.Objects.equals(timeView,stored)){
                timeView=stored;forgetResult();showTimeView();
            }
        }
    }

    private static boolean loadToggle(AtomicFile settings,int enabled){
        try(var input=settings.openRead()){return input.read()==enabled && input.read()==-1;}
        catch(IOException|RuntimeException unreadable){return false;}
    }
    private static boolean saveToggle(AtomicFile settings,boolean value,int enabled,int disabled){
        return saveToken(settings,value?enabled:disabled);
    }
    private static boolean saveToken(AtomicFile settings,int token){
        FileOutputStream out=null;
        try{
            out=settings.startWrite();out.write(token);out.getFD().sync();
            settings.finishWrite(out);out=null;
            try(var input=settings.openRead()){return input.read()==token && input.read()==-1;}
        }catch(IOException|RuntimeException failure){
            if(out!=null)settings.failWrite(out);
            return false;
        }
    }
    private boolean loadDisplayMmol(){return loadToggle(unitSettings,'M');}
    private boolean saveDisplayMmol(boolean mmol){return saveToggle(unitSettings,mmol,'M','G');}
    private static AtomicFile autoSourceSettings(android.content.Context context){
        return new AtomicFile(new File(context.getNoBackupFilesDir(),"cgm-auto-source.v1"));
    }
    static String configuredAutoSource(android.content.Context context){
        var mode=loadSourceMode(autoSourceSettings(context));
        if(mode==null)return "Канал xDrip: выберите заново";
        if(mode==SourceMode.PROVIDER && WorkXdripPin.APK_SHA.isEmpty())
            return "Канал xDrip: ContentProvider не настроен";
        return "Канал xDrip: "+mode.label;
    }
    private static SourceMode loadSourceMode(AtomicFile sourceModeSettings){
        try(var input=sourceModeSettings.openRead()){
            int token=input.read();
            if(input.read()!=-1)return null;
            for(var mode:SourceMode.values())if(mode.token==token)return mode;
            return null;
        }catch(FileNotFoundException absent){
            return sourceModeSettings.getBaseFile().exists()?null:SourceMode.AUTO;
        }catch(IOException|RuntimeException unavailable){return null;}
    }
    private void showSourceMode(){
        sourceModeButton.setText("Канал автопросмотра: "+(sourceMode==null?"выберите заново":sourceMode.label));
    }
    private void changeSourceMode(){
        if(!visible || !hasWindowFocus() || legacyPolling || current!=null || !new WorkingOwnerState(this).ready())return;
        var selected=sourceMode==null?SourceMode.AUTO:sourceMode.next();
        forgetResult();
        if(!saveToken(sourceModeSettings,selected.token)){
            sourceMode=null;showSourceMode();result.setText("Не удалось сохранить канал автопросмотра.");return;
        }
        sourceMode=selected;showSourceMode();
    }
    private void showAutoOpen(){
        autoOpen.setText("Автозапуск просмотра xDrip: "+(startOnOpen?"вкл.":"выкл."));
    }
    private void maybeStartOnOpen(){
        if(!autoOpenPending || !visible || !hasWindowFocus() || isFinishing() || isDestroyed())return;
        autoOpenPending=false;
        if(legacyAuto!=null && !legacyPolling && current==null && new WorkingOwnerState(this).ready())toggleLegacy();
    }
    private void showDisplayUnits(){
        viewUnits.setText("Единицы просмотра: "+(displayMmol?"ммоль/л":"мг/дл"));
        if(webPlot!=null)webPlot.displayMmol(displayMmol);
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        statusOnlyForHome=HomeCgmStatus.ACTION.equals(getIntent().getAction());
        settingsStatusOnly=SETTINGS_STATUS_ONLY.equals(getIntent().getAction());
        if(settingsStatusOnly && (!WorkLedgerMode.functional() || !WorkLedgerMode.canStart(this)
                || !new WorkingOwnerState(this).ready())){finish();return;}
        boolean statusOnly=statusOnlyForHome||settingsStatusOnly;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var outer=new ScrollView(this);
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        int padding=Math.round(18*getResources().getDisplayMetrics().density);
        panel.setOnApplyWindowInsetsListener((v,insets)->{
            var bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(padding+bars.left,padding+bars.top,padding+bars.right,padding+bars.bottom);return insets;
        });
        var title=new TextView(this);title.setText(settingsStatusOnly?"Диагностика xDrip":"Состояние источника xDrip");title.setTextSize(22);
        panel.addView(title);
        var note=new TextView(this);
        boolean functional=WorkLedgerMode.functional();
        boolean hasConfiguredSource=!WorkXdripPin.SHA.isEmpty();
        boolean canPreview=!statusOnly && functional && hasConfiguredSource && WorkLedgerMode.canStart(this);
        note.setText(settingsStatusOnly
            ? "Только ручная проверка связи. Показания не показываются, история не ведётся."
            : canPreview
            ? "Технический просмотр. Значение не проверено, не сохраняется и не предназначено для лечебных решений."
            : functional && !hasConfiguredSource
                ? "Источник xDrip не настроен в этой сборке."
                : "Только проверка источника. Значения не показываются, история не ведётся.");
        panel.addView(note);
        check=new Button(this);check.setText(settingsStatusOnly?"Проверка связи":"Проверить источник");
        if(settingsStatusOnly)check.setFilterTouchesWhenObscured(true);
        check.setOnClickListener(v->{
            if(settingsStatusOnly && (!hasWindowFocus() || !new WorkingOwnerState(this).ready()))return;
            begin(false);
        });
        panel.addView(check);
        if(!statusOnly && functional && !hasConfiguredSource && WorkLedgerMode.canStart(this)){
            versionOnly=new Button(this);versionOnly.setText("Узнать код версии xDrip");
            versionOnly.setOnClickListener(v->readInstalledVersion());panel.addView(versionOnly);
        }
        if(canPreview){
            preview=new Button(this);preview.setText("Показать одно показание xDrip");
            preview.setOnClickListener(v->begin(true));panel.addView(preview);
        }
        if(!statusOnly && functional && WorkLedgerMode.canStart(this) && new WorkingOwnerState(this).ready()){
            legacy=new Button(this);legacy.setText("Проверить веб-службу xDrip (V1/V2)");
            legacy.setOnClickListener(v->beginLegacy(false));panel.addView(legacy);
            legacyAuto=new Button(this);legacyAuto.setText("Включить просмотр как в V2");
            legacyAuto.setOnClickListener(v->toggleLegacy());panel.addView(legacyAuto);
            sourceModeSettings=autoSourceSettings(this);
            sourceMode=loadSourceMode(sourceModeSettings);
            sourceModeButton=new Button(this);showSourceMode();
            sourceModeButton.setOnClickListener(v->changeSourceMode());panel.addView(sourceModeButton);
            viewSettings=new AtomicFile(new File(getNoBackupFilesDir(),"cgm-view-zone.v1"));
            timeView=loadTimeView();
            viewZone=new Button(this);viewZone.setOnClickListener(v->switchTimeView());panel.addView(viewZone);
            showTimeView();
            unitSettings=new AtomicFile(new File(getNoBackupFilesDir(),"cgm-view-units.v1"));
            displayMmol=loadDisplayMmol();
            viewUnits=new Button(this);showDisplayUnits();
            viewUnits.setOnClickListener(v->{
                if(!visible||!hasWindowFocus()||legacyPolling||current!=null||!new WorkingOwnerState(this).ready())return;
                var next=!displayMmol;
                forgetResult();
                if(!saveDisplayMmol(next)){
                    result.setText("Не удалось подтвердить сохранение единиц просмотра.");return;
                }
                displayMmol=next;showDisplayUnits();
            });panel.addView(viewUnits);
            var graphActions=new LinearLayout(this);
            graphActions.setOrientation(LinearLayout.HORIZONTAL);
            openWebPlot=new Button(this);openWebPlot.setText("График отдельной веб-истории");
            openWebPlot.setOnClickListener(v->renderWebPlot());
            graphActions.addView(openWebPlot,new LinearLayout.LayoutParams(0,-2,2f));
            plotPeriod=new Button(this);plotPeriod.setVisibility(android.view.View.GONE);
            plotPeriod.setOnClickListener(v->{
                if(!visible||!hasWindowFocus()||current!=null||legacyPolling)return;
                webPeriod=webPeriod.next();renderWebPlot();
            });
            graphActions.addView(plotPeriod,new LinearLayout.LayoutParams(0,-2,1.4f));
            panel.addView(graphActions);
            if(canPreview && !WorkXdripPin.APK_SHA.isEmpty()){
                legacyHistory=new Button(this);legacyHistory.setText("Проверить историю xDrip (V2)");
                legacyHistory.setOnClickListener(v->beginHistory());panel.addView(legacyHistory);
                saveWebHistory=new Button(this);saveWebHistory.setText("Сохранить отдельно, без журнала");
                saveWebHistory.setVisibility(android.view.View.GONE);
                saveWebHistory.setOnClickListener(v->persistHistory());panel.addView(saveWebHistory);
            }
        }
        result=new TextView(this);result.setText(INITIAL);
        result.setSaveEnabled(false);
        result.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(result);
        if(statusOnlyForHome){
            carryStatus=new Button(this);carryStatus.setText("Вернуться со статусом");
            carryStatus.setVisibility(android.view.View.GONE);carryStatus.setFilterTouchesWhenObscured(true);
            carryStatus.setOnClickListener(v->{
                if(homeStatus==null||!visible||!hasWindowFocus()||!new WorkingOwnerState(this).ready())return;
                if(homeStatus==DisplaySourceStatus.State.RECENT_DISPLAY_ONLY
                        && SystemClock.elapsedRealtime()>=homeStatusUntil){resetHomeStatus();return;}
                setResult(RESULT_OK,new Intent().putExtra(HomeCgmStatus.STATE,homeStatus.name())
                    .putExtra(HomeCgmStatus.TIME,homeStatusAt).putExtra(HomeCgmStatus.UNTIL,homeStatusUntil));
                finish();
            });
            panel.addView(carryStatus);
        }
        if(openWebPlot!=null){
            webPlot=new WorkWebHistoryPlot(this);
            webPlot.displayMmol(displayMmol);
            webPlot.setOnPoint(point->{
                if(!visible||!hasWindowFocus()||current!=null||legacyPolling
                    ||!new WorkingOwnerState(this).ready())return;
                var utc=timeView!=null&&timeView.utc();
                var zone=utc?ZoneId.of("UTC"):ZoneId.systemDefault();
                var time=DateTimeFormatter.ofPattern("dd.MM HH:mm:ss").withZone(zone);
                result.setText("Точка веб-истории: "+WorkWebHistoryPlot.display(java.math.BigDecimal.valueOf(point.mgDl()),displayMmol)
                    +" · "+time.format(Instant.ofEpochMilli(point.measuredMs()))+(utc?" UTC":"")
                    +"\nИсточник не подтверждён. Не для лечения.");
            });
            webPlot.setVisibility(android.view.View.GONE);
            panel.addView(webPlot,new LinearLayout.LayoutParams(-1,Math.round(155*getResources().getDisplayMetrics().density)));
        }
        if(legacyAuto!=null){
            autoOpenSettings=new AtomicFile(new File(getNoBackupFilesDir(),"cgm-auto-open.v1"));
            autoOpen=new Button(this);
            autoOpen.setOnClickListener(v->{
                if(!visible||!hasWindowFocus()||legacyPolling||current!=null||!new WorkingOwnerState(this).ready())return;
                if(saveToggle(autoOpenSettings,!startOnOpen,'Y','N')){
                    startOnOpen=!startOnOpen;showAutoOpen();
                }else result.setText("Не удалось сохранить настройку автозапуска xDrip.");
            });
            startOnOpen=loadToggle(autoOpenSettings,'Y');showAutoOpen();
            panel.addView(autoOpen);
        }
        outer.addView(panel);setContentView(outer);panel.requestApplyInsets();
    }
    @Override protected void onStart(){super.onStart();visible=true;}
    @Override protected void onResume(){
        super.onResume();
        if(!WorkLedgerMode.functional())return;
        visible=true;
        if(viewZone!=null){timeView=loadTimeView();showTimeView();}
        if(viewUnits!=null){displayMmol=loadDisplayMmol();showDisplayUnits();}
        if((!WorkXdripPin.SHA.isEmpty() || versionOnly!=null) && !observingSource){
            var filter=new IntentFilter(Intent.ACTION_PACKAGE_CHANGED);
            filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
            filter.addAction(Intent.ACTION_PACKAGE_ADDED);
            filter.addDataScheme("package");
            filter.addDataSchemeSpecificPart(XdripDisplayContract.DEFAULT_PACKAGE,PatternMatcher.PATTERN_LITERAL);
            registerReceiver(sourcePackageChange,filter,Context.RECEIVER_NOT_EXPORTED);
            observingSource=true;
        }
        if((legacy!=null || hidesWhenCovered()) && !observingClock){
            var clockFilter=new IntentFilter(Intent.ACTION_TIME_CHANGED);
            clockFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            registerReceiver(clockChange,clockFilter,Context.RECEIVER_NOT_EXPORTED);
            observingClock=true;
        }
        if(autoOpen!=null){
            startOnOpen=loadToggle(autoOpenSettings,'Y');showAutoOpen();
            autoOpenPending=startOnOpen;
            maybeStartOnOpen();
        }
    }
    @Override protected void onPause(){
        autoOpenPending=false;
        if(observingSource){
            observingSource=false;
            unregisterReceiver(sourcePackageChange);
        }
        if(observingClock){
            observingClock=false;
            unregisterReceiver(clockChange);
        }
        if(WorkLedgerMode.functional())clearVisibleResult();
        super.onPause();
    }
    @Override protected void onStop(){clearVisibleResult();super.onStop();}
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)maybeStartOnOpen();
        // The notification shade can cover the screen without pausing the Activity.
        if(!focused && result!=null){
            if(legacyPolling){stopLegacy();forgetResult();}
            else if(hidesWhenCovered())forgetResult();
        }
    }
    private boolean hidesWhenCovered(){
        return WorkLedgerMode.functional() && !WorkXdripPin.SHA.isEmpty();
    }
    private void clearVisibleResult(){
        visible=false;stopLegacy();forgetResult();
    }
    private void forgetResult(){
        resetHomeStatus();
        clearHistory();
        main.removeCallbacks(expireRecent);
        if(current!=null)cancel(current);
        result.setText(INITIAL);
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}

    private void readInstalledVersion(){
        if(!visible || !hasWindowFocus() || versionOnly==null || !WorkXdripPin.SHA.isEmpty()
                || !WorkLedgerMode.canStart(this) || isFinishing() || isDestroyed())return;
        try {
            // Package metadata only. Do not ask the provider, trust a certificate or enable preview.
            var direct=getPackageManager().getPackageInfo(XdripDisplayContract.DEFAULT_PACKAGE,
                PackageManager.PackageInfoFlags.of(0));
            long version=direct.getLongVersionCode();
            if(version<=0){result.setText("Код версии xDrip недоступен. Показания не читались.");return;}
            String name=direct.versionName;
            if(name==null || !name.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,79}")){
                result.setText("Код версии xDrip: "+version+". Полная версия недоступна. Источник не подтверждён. Показания не читались.");
                return;
            }
            result.setText("Код версии xDrip: "+version+". Полная версия: "+name+". Источник не подтверждён. Показания не читались.");
        }catch(PackageManager.NameNotFoundException missing){
            result.setText("Пакет xDrip не найден. Показания не читались.");
        }catch(RuntimeException unavailable){
            result.setText("Код версии xDrip недоступен. Показания не читались.");
        }
    }

    private void toggleLegacy(){
        if(legacyPolling){stopLegacy();forgetResult();setButtons(true);return;}
        if(!visible || !hasWindowFocus() || current!=null || !new WorkingOwnerState(this).ready())return;
        if(sourceMode==null){result.setText("Выберите канал автопросмотра заново.");return;}
        if(sourceMode==SourceMode.PROVIDER && WorkXdripPin.APK_SHA.isEmpty()){
            result.setText("ContentProvider не настроен в этой сборке. Веб-служба не запрашивалась.");return;
        }
        clearHistory();legacyPolling=true;lastLegacy=null;legacyAuto.setText("Остановить просмотр V2");
        setButtons(false);
        legacyTick.run();
    }

    private void stopLegacy(){
        if(!legacyPolling)return;
        legacyPolling=false;lastLegacy=null;main.removeCallbacks(legacyTick);
        legacyAuto.setText("Включить просмотр как в V2");setButtons(current==null);
    }

    private void beginLegacy(boolean auto){
        if(!visible || !hasWindowFocus() || current!=null || legacy==null
                || !WorkLedgerMode.canStart(this) || !(new WorkingOwnerState(this)).ready()
                || isFinishing() || isDestroyed())return;
        main.removeCallbacks(expireRecent);
        clearHistory();
        var sign=new CancellationSignal();current=sign;setButtons(false);
        var route=auto?sourceMode:SourceMode.WEB;
        result.setText(route==SourceMode.PROVIDER?"Проверяю ContentProvider…":"Проверяю локальную веб-службу…");
        var utc=timeView!=null && timeView.utc();
        var timestamp=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(utc?ZoneId.of("UTC"):ZoneId.systemDefault());
        var zoneLabel=utc?" UTC":"";
        deadline=()->{if(current==sign){cancel(sign);result.setText(route==SourceMode.PROVIDER
            ?"ContentProvider не ответил вовремя.":"Веб-служба не ответила вовремя.");}};
        main.postDelayed(deadline,auto?9_000:5_000);
        try{
            worker.execute(()->{
                String status="";
                Instant measuredAt=null;
                java.math.BigDecimal originalMgDl=null;
                LegacySeen fallback=null;
                if(route!=SourceMode.PROVIDER) try{
                    var batch=XdripHttpReader.readLatestV2("local-owner",Clock.systemUTC(),new CgmIntake(Duration.ZERO));
                    if(batch.readings().isEmpty()){
                        status="Локальная веб-служба ответила, но записей нет.";
                    }else{
                        var reading=batch.readings().get(0);
                        var measured=reading.raw().measured();
                        var received=reading.received();
                        if(reading.quality()!=CgmIntake.Quality.UNVERIFIED_SOURCE || measured.isAfter(received)){
                            status="Ответ веб-службы не прошёл проверку формата или времени.";
                        }else if(Duration.between(measured,received).compareTo(Duration.ofMinutes(15))>0){
                            status="Локальная веб-служба вернула старую запись. Источник не подтверждён.";
                        }else{
                            measuredAt=measured;
                            originalMgDl=reading.raw().value();
                            if(auto){
                                status="Веб-служба: "+WorkWebHistoryPlot.display(reading.raw().value(),displayMmol)+" · "+timestamp.format(measured)+zoneLabel
                                    +"\nИсточник не подтверждён. Только просмотр, без записи или расчёта доз.";
                            }else status="Локальная веб-служба вернула свежую запись. Источник не подтверждён, в журнал не записано.";
                        }
                    }
                }catch(IOException|RuntimeException failed){status="Локальная веб-служба недоступна или ответ отклонён.";}
                // V2 tried its normal provider if the web feed was absent, unusable or stale.
                // V4 keeps the existing stricter APK-identity requirement for the fallback.
                if(auto && route!=SourceMode.WEB && measuredAt==null && !WorkXdripPin.APK_SHA.isEmpty() && !sign.isCanceled()){
                    var providerLabel=route==SourceMode.PROVIDER?"ContentProvider":"\nЗапасной ContentProvider";
                    try{
                        var pin=new XdripDisplayContract.Pin(XdripDisplayContract.DEFAULT_PACKAGE,XdripDisplayContract.AUTHORITY,
                            WorkXdripPin.SHA,WorkXdripPin.VERSION,WorkXdripPin.VERSION_NAME);
                        var fb=AndroidDisplayStatus.preview(getApplicationContext(),sign,"local-owner",pin,
                            WorkXdripPin.APK_SHA,Clock.systemUTC(),SOURCE_MAX_AGE,new CgmIntake(Duration.ZERO));
                        status+=providerLabel+": "+message(fb.status().state());
                        if(fb.displayMgDl()!=null){
                            fallback=new LegacySeen(fb.status().measuredAt(),fb.displayMgDl());
                            status+="\n"+WorkWebHistoryPlot.display(fallback.mgDl(),displayMmol)+" · "+timestamp.format(fallback.measured())+zoneLabel
                                +"\nТолько просмотр, без записи или расчёта доз.";
                        }
                    }catch(RuntimeException denied){status+=providerLabel+" недоступен.";}
                }
                String shown=status;
                var incoming=measuredAt==null?fallback:new LegacySeen(measuredAt,originalMgDl);
                var maxAge=fallback==null?Duration.ofMinutes(15):SOURCE_MAX_AGE;
                main.post(()->{
                    if(current!=sign || !visible || isFinishing() || isDestroyed())return;
                    finish(sign);
                    if(!hasWindowFocus() || auto&&!legacyPolling || !new WorkingOwnerState(this).ready())return;
                    if(auto && incoming!=null){
                        // Both transports feed one live view: switching routes cannot turn an older
                        // sample into the current one. This watermark never leaves the screen session.
                        if(lastLegacy!=null){
                            int order=incoming.measured().compareTo(lastLegacy.measured());
                            if(order<0 || order==0&&incoming.mgDl().compareTo(lastLegacy.mgDl())!=0){
                                result.setText(order<0?"Получена более ранняя запись. Текущий просмотр не обновлён."
                                    :"Несовпадающие показания с одинаковым временем. Просмотр отклонён.");
                                return;
                            }
                        }
                        long ttl=WorkSourcePreviewAge.remainingMillis(incoming.measured(),Instant.now(),maxAge,RECENT_STATUS_MS);
                        if(ttl<=0){result.setText(EXPIRED);return;}
                        lastLegacy=incoming;
                        result.setText(shown);main.postDelayed(expireRecent,ttl);
                    }else{
                        result.setText(shown);main.postDelayed(expireRecent,RECENT_STATUS_MS);
                    }
                });
            });
        }catch(RejectedExecutionException busy){
            finish(sign);result.setText("Предыдущий запрос ещё завершается.");
        }
    }

    private void clearHistory(){
        stagedHistory=null;
        if(webPlot!=null){webPlot.clear();webPlot.setVisibility(android.view.View.GONE);}
        if(plotPeriod!=null)plotPeriod.setVisibility(android.view.View.GONE);
        if(saveWebHistory!=null)saveWebHistory.setVisibility(android.view.View.GONE);
    }
    private void renderWebPlot(){
        if(webPlot==null||!visible||!hasWindowFocus()||current!=null||legacyPolling||isFinishing()||isDestroyed())return;
        clearHistory();main.removeCallbacks(expireRecent);
        var period=webPeriod;
        var signal=new CancellationSignal();current=signal;setButtons(false);
        result.setText("Читаю сохранённую веб-историю…");
        try{
            worker.execute(()->{
                long now=System.currentTimeMillis();
                WorkWebHistoryArchive.Window loaded=null;
                try(var ledger=new CoreFactLedger(getApplicationContext());
                    var archive=new WorkWebHistoryArchive(getApplicationContext())){
                    var owner=new WorkingOwnerState(getApplicationContext());
                    var head=ledger.head(WorkingOwnerState.PROFILE);
                    if(owner.ready()&&head!=null){
                        var rows=archive.recent(head.epoch(),now,period,getApplicationContext());
                        var after=ledger.head(WorkingOwnerState.PROFILE);
                        if(after!=null&&after.epoch()==head.epoch()&&owner.ready())loaded=rows;
                    }
                }catch(RuntimeException unavailable){loaded=null;}
                var window=loaded;
                main.post(()->{
                    if(current!=signal||!visible||isFinishing()||isDestroyed())return;
                    finish(signal);
                    if(!hasWindowFocus()||!new WorkingOwnerState(this).ready())return;
                    if(window==null){result.setText("Веб-история недоступна.");return;}
                    plotPeriod.setText("Период графика: "+period.hours+" ч");
                    plotPeriod.setVisibility(android.view.View.VISIBLE);
                    if(window.points().isEmpty()){
                        result.setText("В отдельной веб-истории нет сохранённых точек за "+period.label+".");return;
                    }
                    result.setText("Неподтверждённая веб-история: "+window.points().size()
                        +" точек за "+period.label+(window.clipped()?" (только последние 288).":".")+" Не для лечения.");
                    webPlot.show(window.points(),now,period);webPlot.setVisibility(android.view.View.VISIBLE);
                });
            });
        }catch(RejectedExecutionException busy){finish(signal);result.setText("Предыдущий запрос ещё завершается.");}
    }

    private void persistHistory(){
        var pending=stagedHistory;
        if(pending==null||!visible||!hasWindowFocus()||current!=null||isFinishing()||isDestroyed())return;
        clearHistory();
        main.removeCallbacks(expireRecent);
        var signal=new CancellationSignal();current=signal;setButtons(false);
        try{
            worker.execute(()->{
                String text="Историю сохранить не удалось.";
                try(var ledger=new CoreFactLedger(getApplicationContext())){
                    var owner=new WorkingOwnerState(getApplicationContext());
                    var head=ledger.head(WorkingOwnerState.PROFILE);
                    if(!owner.ready()||head==null||head.epoch()!=pending.epoch()){
                        text="Профиль изменился. История не сохранена.";
                    }else if(!signal.isCanceled()){
                        try(var history=new WorkWebHistoryArchive(getApplicationContext())){
                            var r=history.save(pending.epoch(),pending.review());
                            text=r.conflict()?"Есть конфликт с сохранённой записью. Новые записи не добавлены."
                                :"Сохранено отдельно: "+r.added()+", повторов: "+r.same()+". Журнал не изменён.";
                        }
                    }
                }catch(RuntimeException unavailable){text="Историю сохранить не удалось.";}
                var shown=text;
                main.post(()->{
                    if(current!=signal||!visible||isFinishing()||isDestroyed())return;
                    finish(signal);if(hasWindowFocus())result.setText(shown);
                });
            });
        }catch(RejectedExecutionException busy){finish(signal);result.setText("Предыдущий запрос ещё завершается.");}
    }

    private void beginHistory(){
        if(legacyHistory==null || legacyPolling || !visible || !hasWindowFocus() || current!=null
                || WorkXdripPin.APK_SHA.isEmpty() || !WorkLedgerMode.canStart(this)
                || !new WorkingOwnerState(this).ready() || isFinishing() || isDestroyed())return;
        clearHistory();main.removeCallbacks(expireRecent);
        var signal=new CancellationSignal();current=signal;setButtons(false);
        result.setText("Сверяю опорное показание для истории…");
        deadline=()->{if(current==signal){cancel(signal);result.setText("Проверка истории не завершилась вовремя.");}};
        main.postDelayed(deadline,9_000);
        try{
            worker.execute(()->{
                String status;
                StagedHistory candidate=null;
                try(var ledger=new CoreFactLedger(getApplicationContext())){
                    var initial=ledger.head(WorkingOwnerState.PROFILE);
                    if(initial==null)throw new IllegalStateException("Profile absent");
                    var clock=Clock.systemUTC();var intake=new CgmIntake(Duration.ZERO);
                    var pin=new XdripDisplayContract.Pin(XdripDisplayContract.DEFAULT_PACKAGE,XdripDisplayContract.AUTHORITY,
                        WorkXdripPin.SHA,WorkXdripPin.VERSION,WorkXdripPin.VERSION_NAME);
                    var anchor=AndroidDisplayStatus.preview(getApplicationContext(),signal,"local-owner",pin,
                        WorkXdripPin.APK_SHA,clock,SOURCE_MAX_AGE,intake);
                    signal.throwIfCanceled();
                    if(anchor.displayMgDl()==null)status="Опорное показание xDrip недоступно. История не запрашивалась.";
                    else{
                        var reference=new XdripSgvAdapter.HistoryAnchor(anchor.status().measuredAt(),clock.instant(),anchor.displayMgDl());
                        var reviewed=XdripHttpReader.readHistoryV2("local-owner",reference,clock,intake);
                        var latest=ledger.head(WorkingOwnerState.PROFILE);
                        if(latest==null||latest.epoch()!=initial.epoch())throw new IllegalStateException("Profile changed");
                        if(reviewed.state()==XdripSgvAdapter.HistoryState.MATCHED_UNVERIFIED&&!reviewed.readings().isEmpty())
                            candidate=new StagedHistory(latest.epoch(),reviewed);
                        status=switch(reviewed.state()){
                            case NEEDS_ANCHOR -> "Опорное показание устарело. История не принята.";
                            case EMPTY -> "Веб-служба не вернула историю.";
                            case INVALID -> "Формат или время записей истории не прошли проверку.";
                            case ANCHOR_MISMATCH -> "История не совпала с опорным показанием. Записи не приняты.";
                            case CONFLICT -> "В истории разные значения с одинаковым временем. Записи не приняты.";
                            case MATCHED_UNVERIFIED -> "История совпала с опорой: "+reviewed.readings().size()
                                +". Источник истории не подтверждён, журнал не изменён.";
                        };
                    }
                }catch(IOException|RuntimeException failed){status="История недоступна, журнал не изменён.";candidate=null;}
                String shown=status;
                var pending=candidate;
                main.post(()->{
                    if(current!=signal || !visible || isFinishing() || isDestroyed())return;
                    finish(signal);
                    if(!hasWindowFocus() || !new WorkingOwnerState(this).ready())return;
                    result.setText(shown);
                    if(pending!=null){stagedHistory=pending;saveWebHistory.setVisibility(android.view.View.VISIBLE);}
                    main.postDelayed(expireRecent,RECENT_STATUS_MS);
                });
            });
        }catch(RejectedExecutionException busy){
            finish(signal);result.setText("Предыдущий запрос ещё завершается.");
        }
    }

    private void resetHomeStatus(){
        homeStatus=null;
        if(carryStatus!=null)carryStatus.setVisibility(android.view.View.GONE);
    }
    private void offerHomeStatus(DisplaySourceStatus.State state,long renderedAt,long ttl){
        if(!statusOnlyForHome||carryStatus==null||!new WorkingOwnerState(this).ready())return;
        boolean recent=state==DisplaySourceStatus.State.RECENT_DISPLAY_ONLY;
        if(recent && (ttl<=0 || renderedAt<0 || renderedAt>Long.MAX_VALUE-ttl))return;
        homeStatus=state;homeStatusAt=renderedAt;homeStatusUntil=recent?renderedAt+ttl:-1;
        carryStatus.setVisibility(android.view.View.VISIBLE);
    }
    private void begin(boolean show){
        if(!visible || current!=null || (hidesWhenCovered() && !hasWindowFocus())
            || (show && (!WorkLedgerMode.functional() || !WorkLedgerMode.canStart(this))))return;
        resetHomeStatus();
        main.removeCallbacks(expireRecent);
        if(WorkXdripPin.SHA.isEmpty()){
            result.setText("Источник не настроен. Чтение не выполнялось.");
            if(!show)offerHomeStatus(DisplaySourceStatus.State.NOT_CONFIGURED,SystemClock.elapsedRealtime(),0);
            return;
        }
        clearHistory();
        var pin=new XdripDisplayContract.Pin(XdripDisplayContract.DEFAULT_PACKAGE,XdripDisplayContract.AUTHORITY,
            WorkXdripPin.SHA,WorkXdripPin.VERSION,WorkXdripPin.VERSION_NAME);
        var zone=timeView!=null && timeView.utc()?ZoneId.of("UTC"):ZoneId.systemDefault();
        var signal=new CancellationSignal();current=signal;setButtons(false);
        result.setText("Проверяю соединение…");
        deadline=()->{if(current==signal){cancel(signal);result.setText("xDrip не ответил вовремя.");}};
        main.postDelayed(deadline,5_000);
        try {
            worker.execute(()->{
                var status=new DisplaySourceStatus.Status(DisplaySourceStatus.State.UNAVAILABLE,null);
                String display=null;
                try{
                    var clock=Clock.systemUTC();
                    var intake=new CgmIntake(Duration.ZERO);
                    if(show){
                        var snapshot=AndroidDisplayStatus.preview(getApplicationContext(),signal,"local-owner",pin,WorkXdripPin.APK_SHA,clock,SOURCE_MAX_AGE,intake);
                        if(snapshot.displayMgDl()!=null){
                            var time=DateTimeFormatter.ofPattern("dd.MM HH:mm:ss").withZone(zone);
                            display="xDrip: "+WorkWebHistoryPlot.display(snapshot.displayMgDl(),displayMmol)
                                +" · "+time.format(snapshot.status().measuredAt())+"\nТолько просмотр. Не для расчёта доз.";
                        }
                        status=snapshot.status();
                    }else{
                        status=AndroidDisplayStatus.check(getApplicationContext(),signal,"local-owner",pin,WorkXdripPin.APK_SHA,clock,SOURCE_MAX_AGE,intake);
                    }
                }catch(RuntimeException error){
                    if(!WorkXdripPin.APK_SHA.isEmpty()&&"ranchu".equals(android.os.Build.HARDWARE)&&android.os.Build.VERSION.SDK_INT==36)
                        android.util.Log.w("GP4SourceProof","status_exception_"+error.getClass().getSimpleName());
                }
                final var checked=status;
                final long observedElapsed=SystemClock.elapsedRealtime();
                final long initialBudget=checked.state()==DisplaySourceStatus.State.RECENT_DISPLAY_ONLY
                    ?WorkSourcePreviewAge.remainingMillis(checked.measuredAt(),Instant.now(),SOURCE_MAX_AGE,RECENT_STATUS_MS):0;
                final var previewText=display;
                main.post(()->{
                    if(!visible || current!=signal || isFinishing())return;
                    finish(signal);
                    if(hidesWhenCovered() && !hasWindowFocus()){result.setText(INITIAL);return;}
                    final long renderedAt=SystemClock.elapsedRealtime();
                    long ttl=0;
                    if(checked.state()==DisplaySourceStatus.State.RECENT_DISPLAY_ONLY){
                        ttl=WorkSourcePreviewAge.remainingAtHandoff(checked.measuredAt(),Instant.now(),SOURCE_MAX_AGE,
                            RECENT_STATUS_MS,initialBudget,observedElapsed,renderedAt);
                        if(ttl<=0){result.setText(EXPIRED);return;}
                    }
                    result.setText(previewText==null?message(checked.state()):previewText);
                    if(!show)offerHomeStatus(checked.state(),renderedAt,ttl);
                    if(ttl>0)main.postDelayed(expireRecent,ttl);
                });
            });
        }catch(RejectedExecutionException busy){finish(signal);result.setText("Предыдущий запрос ещё завершается.");}
    }
    private void expireRecent(){if(visible && current==null && !isFinishing()){resetHomeStatus();clearHistory();result.setText(EXPIRED);}}
    private void finish(CancellationSignal signal){
        if(current!=signal)return;
        current=null;main.removeCallbacks(deadline);deadline=null;setButtons(true);
    }
    private void setButtons(boolean enabled){
        check.setEnabled(enabled&&!legacyPolling);
        if(preview!=null)preview.setEnabled(enabled&&!legacyPolling);
        if(legacy!=null)legacy.setEnabled(enabled&&!legacyPolling);
        if(legacyHistory!=null)legacyHistory.setEnabled(enabled&&!legacyPolling);
        if(sourceModeButton!=null)sourceModeButton.setEnabled(enabled&&!legacyPolling);
        if(saveWebHistory!=null)saveWebHistory.setEnabled(enabled&&!legacyPolling);
        if(openWebPlot!=null)openWebPlot.setEnabled(enabled&&!legacyPolling);
        if(plotPeriod!=null)plotPeriod.setEnabled(enabled&&!legacyPolling);
        if(autoOpen!=null)autoOpen.setEnabled(enabled&&!legacyPolling);
        if(viewUnits!=null)viewUnits.setEnabled(enabled&&!legacyPolling);
        if(viewZone!=null)viewZone.setEnabled(enabled&&!legacyPolling&&timeView!=null);
        if(versionOnly!=null)versionOnly.setEnabled(enabled&&!legacyPolling);
    }
    private void cancel(CancellationSignal signal){
        finish(signal);
        var task=new Thread(signal::cancel,"xdrip-status-cancel");task.setDaemon(true);task.start();
    }
    private static String message(DisplaySourceStatus.State state){
        return switch(state){
            case NOT_CONFIGURED -> "Источник не настроен. Чтение не выполнялось.";
            case ABSENT -> "Провайдер xDrip не найден.";
            case IDENTITY_REJECTED -> WorkXdripPin.APK_SHA.isEmpty()?"Версия или подпись xDrip не совпадает. Чтение запрещено.":
                "Установка xDrip не совпадает с проверенным APK. Чтение запрещено.";
            case IDENTITY_CHANGED -> "Источник изменился во время запроса. Ответ отброшен.";
            case READ_DENIED -> "xDrip не разрешил чтение.";
            case UNAVAILABLE -> "Источник недоступен.";
            case NO_SAMPLE -> "xDrip не вернул показание. Причина не подтверждена. История не проверена.";
            case INVALID_SAMPLE -> "Ответ xDrip отклонён.";
            case FRESHNESS_UNKNOWN -> "Свежесть ответа не подтверждена.";
            case STALE_DISPLAY_ONLY -> "Показание xDrip устарело. История не проверена.";
            case RECENT_DISPLAY_ONLY -> "xDrip вернул недавнее показание. История не проверена.";
        };
    }
}
