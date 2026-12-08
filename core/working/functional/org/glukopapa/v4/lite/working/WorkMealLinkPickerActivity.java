package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Process;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Functional CORE owner screen: only a chosen opaque fact ID can leave through the result. */
public final class WorkMealLinkPickerActivity extends Activity {
    private static final String ACTION="org.glukopapa.v4.lite.core.action.PICK_MEAL_LINK";
    private static final String RESULT_ID="org.glukopapa.v4.lite.core.extra.MEAL_LINK_ID";
    private static final String M03=WorkingOwnerState.M03;
    private static final ComponentName CALLER=new ComponentName(M03,
        "org.glukopapa.v4.lite.working.WorkInjectionEntryActivity");
    private static final ConfirmedFactWriter.Role ROLE=ConfirmedFactWriter.Role.M03;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private WorkingOwnerState owner;
    private long grant, generation;
    private int uid;
    private boolean foreground,busy;
    private TextView status;
    private LinearLayout rows;
    private Button next,start;
    private ScrollView scroll;
    private ZoneId zone;
    private WorkingJournalReader.Query query;
    private WorkingJournalReader.Continuation cursor;
    private WorkingCorrectionProjection.Scope snapshot;
    private record Read(WorkingJournalReader.Page page,WorkingCorrectionProjection.Scope snapshot) {}

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setResult(RESULT_CANCELED);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        owner=new WorkingOwnerState(this);
        uid=getLaunchedFromUid();
        grant=owner.recordGrant(ROLE);
        if(saved!=null || !verifiedLaunch() || !allowed()){finish();return;}
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        var title=new TextView(this);title.setText("Выберите запись еды в CORE");title.setTextSize(22);root.addView(title);
        var scopeLabel=new TextView(this);scopeLabel.setText("Записи еды за последние 30 дней. Связь только по вашему выбору.");root.addView(scopeLabel);
        status=new TextView(this);root.addView(status);
        scroll=new ScrollView(this);
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        var controls=new LinearLayout(this);root.addView(controls);
        start=button(controls,"Сначала",()->load(true));
        next=button(controls,"Следующая страница",()->load(false));
        button(root,"Отмена",this::finish);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            var bars=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
            int pad=Math.round(16*getResources().getDisplayMetrics().density);
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);
            return insets;
        });
        setContentView(root);root.requestApplyInsets();
    }

    private boolean verifiedLaunch() {
        if(uid<=0 || uid==Process.myUid() || !CALLER.equals(getCallingActivity())
            || !M03.equals(getCallingPackage()) || !M03.equals(getLaunchedFromPackage()))return false;
        try {
            var intent=getIntent();
            return intent!=null && ACTION.equals(intent.getAction()) && getComponentName().equals(intent.getComponent())
                && intent.getData()==null && intent.getClipData()==null && (intent.getExtras()==null || intent.getExtras().isEmpty())
                && (intent.getFlags() & (Intent.FLAG_ACTIVITY_FORWARD_RESULT|Intent.FLAG_GRANT_READ_URI_PERMISSION
                    |Intent.FLAG_GRANT_WRITE_URI_PERMISSION))==0;
        }catch(RuntimeException invalid){return false;}
    }
    private boolean allowed() {
        if(!stillGranted() || !verifiedLaunch())return false;
        return pinnedPeer(getPackageManager(),M03,uid,WorkFactStageProvider.pinned(ROLE));
    }
    private boolean stillGranted() {
        return !isFinishing() && !isDestroyed() && WorkFunctionalLedgerGate.canStart(this)
            && grant>0 && owner.recordGrant(ROLE)==grant && !WorkCorePeripheralMode.installBlocked(this);
    }
    private static boolean pinnedPeer(PackageManager pm,String name,int uid,String pin) {
        try {
            if(pin==null || !pin.matches("[a-f0-9]{64}"))return false;
            var names=pm.getPackagesForUid(uid);
            if(names==null || names.length!=1 || !name.equals(names[0]))return false;
            var pkg=pm.getPackageInfo(name,PackageManager.PackageInfoFlags.of(
                PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA));
            var app=pkg.applicationInfo;
            var meta=app==null?null:app.metaData;
            var certs=pkg.signingInfo==null?null:pkg.signingInfo.getApkContentsSigners();
            if(!name.equals(pkg.packageName) || app==null || !app.enabled || app.uid!=uid || meta==null
                || !"m03".equals(meta.getString("org.glukopapa.v4.lite.work.module"))
                || meta.getInt("org.glukopapa.v4.lite.work.apiMin",0)!=1
                || meta.getInt("org.glukopapa.v4.lite.work.apiMax",0)!=1
                || certs==null || certs.length!=1
                || !pin.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certs[0].toByteArray()))))return false;
            var after=pm.getPackagesForUid(uid);
            return after!=null && after.length==1 && name.equals(after[0]);
        }catch(PackageManager.NameNotFoundException|java.security.NoSuchAlgorithmException|RuntimeException e){return false;}
    }

    @Override protected void onResume(){
        super.onResume();
        if(rows==null || !allowed()){finish();return;}
        foreground=true;load(true);
    }
    @Override protected void onPause(){
        foreground=false;generation++;busy=false;cursor=null;snapshot=null;
        if(rows!=null){rows.removeAllViews();status.setText("");controls();}
        super.onPause();
    }
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}

    private WorkingCorrectionProjection projection(CoreFactLedger ledger){
        return new WorkingCorrectionProjection(ledger.getReadableDatabase(),()->stillGranted()?WorkingOwnerState.PROFILE:null);
    }

    private void load(boolean first) {
        if(!foreground || busy)return;
        if(!allowed()){finish();return;}
        if(!first && (cursor==null || snapshot==null))return;
        if(first){
            zone=ZoneId.systemDefault();
            var today=LocalDate.now(zone);
            query=new WorkingJournalReader.Query(today.minusDays(29).atStartOfDay(zone).toInstant(),
                today.plusDays(1).atStartOfDay(zone).toInstant(),25);
            snapshot=null;cursor=null;
        }
        var expected=snapshot;var continuation=cursor;var range=query;var capturedZone=zone;
        long version=++generation;
        busy=true;rows.removeAllViews();status.setText("Читаю записи еды…");controls();
        io.execute(()->{
            Read read=null;
            try(var ledger=new CoreFactLedger(this)){
                var view=projection(ledger);
                var current=view.open(WorkingOwnerState.PROFILE);
                // Ordinary M03 proposals cannot acquire a restored epoch.
                if(current!=null && current.epoch()==0 && (expected==null || expected.equals(current))){
                    var reader=WorkLedgerMode.reader(ledger,()->stillGranted()?WorkingOwnerState.PROFILE:null);
                    var page=reader.page(new WorkingJournalReader.ReadScope(current.profile(),current.epoch()),range,continuation);
                    if(page.status()==WorkingJournalReader.Status.OK && page.revision()==current.factRevision()
                        && page.correctionSequence()==current.correctionSequence() && current.equals(view.open(current.profile())))
                        read=new Read(page,current);
                }
            }catch(RuntimeException unavailable){/* closed state */}
            var result=read;
            runOnUiThread(()->{
                if(!foreground || version!=generation || isFinishing() || isDestroyed())return;
                if(!allowed()){finish();return;}
                busy=false;
                if(!capturedZone.equals(ZoneId.systemDefault())){load(true);return;}
                if(result==null || !sameCurrent(result.snapshot())){
                    unavailable();return;
                }
                snapshot=result.snapshot();cursor=result.page().next();
                for(var fact:result.page().facts()){
                    if(fact.payload() instanceof WorkingFactPayload.MealFact meal){
                        var label=DateTimeFormatter.ofPattern("dd.MM HH:mm:ss").format(fact.occurred().atZone(capturedZone));
                        var firstItem=safeItem(meal.meal().items().get(0).productId());
                        var suffix=meal.meal().items().size()>1?" · позиций: "+meal.meal().items().size():"";
                        // Short code helps owner distinguish identical meal labels and timestamps.
                        var caption=label+(firstItem.isEmpty()?"":" · "+firstItem)+suffix+" · "+fact.id().substring(0,8);
                        button(rows,caption,()->choose(fact.id(),result.snapshot(),version));
                    }
                }
                status.setText(rows.getChildCount()==0?(cursor==null?"На этой странице записей еды нет. Следующей страницы нет."
                    :"На этой странице записей еды нет. Есть следующая страница."):"Выберите одну запись еды.");
                scroll.scrollTo(0,0);controls();
            });
        });
    }

    private static String safeItem(String label) {
        // Bounded text from an already owner-visible row, only in this secure CORE window.
        var safe=new StringBuilder();
        label.codePoints().filter(cp->!Character.isISOControl(cp) && Character.getType(cp)!=Character.FORMAT
            && Character.getType(cp)!=Character.LINE_SEPARATOR && Character.getType(cp)!=Character.PARAGRAPH_SEPARATOR)
            .limit(36).forEach(safe::appendCodePoint);
        return safe.toString().strip();
    }

    private boolean sameCurrent(WorkingCorrectionProjection.Scope expected) {
        try(var ledger=new CoreFactLedger(this)){
            return expected.equals(projection(ledger).open(expected.profile()));
        }catch(RuntimeException unavailable){return false;}
    }

    private void choose(String id,WorkingCorrectionProjection.Scope expected,long version) {
        if(!foreground || busy || version!=generation || !expected.equals(snapshot))return;
        if(!allowed()){finish();return;}
        if(!zone.equals(ZoneId.systemDefault())){load(true);return;}
        busy=true;controls();
        io.execute(()->{
            boolean current=false;
            try(var ledger=new CoreFactLedger(this)){
                var view=projection(ledger).read(expected,id);
                current=(view.status()==WorkingCorrectionProjection.Status.ORIGINAL
                    || view.status()==WorkingCorrectionProjection.Status.AMENDED)
                    && view.effective()!=null && id.equals(view.effective().factId())
                    && view.effective().payload() instanceof WorkingFactPayload.MealFact;
            }catch(RuntimeException unavailable){/* closed state */}
            boolean selected=current;
            runOnUiThread(()->{
                if(!foreground || version!=generation || isFinishing() || isDestroyed())return;
                if(!allowed()){finish();return;}
                synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK){
                    if(!selected || !zone.equals(ZoneId.systemDefault()) || !sameCurrent(expected)){
                        unavailable();return;
                    }
                    if(!allowed()){finish();return;}
                    // No amount, item, time, grants, or journal fields in the direct result.
                    setResult(RESULT_OK,new Intent().putExtra(RESULT_ID,id));
                    finish();
                }
            });
        });
    }

    private void unavailable(){
        busy=false;cursor=null;snapshot=null;rows.removeAllViews();
        status.setText("Записи изменились или недоступны. Нажмите «Сначала».");
        controls();
    }
    private void controls(){
        start.setEnabled(foreground&&!busy);
        next.setEnabled(foreground&&!busy&&cursor!=null);
        for(int i=0;i<rows.getChildCount();i++)rows.getChildAt(i).setEnabled(foreground&&!busy);
    }
    private Button button(LinearLayout into,String caption,Runnable action){
        var b=new Button(this);b.setText(caption);b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v->action.run());into.addView(b);return b;
    }
}
