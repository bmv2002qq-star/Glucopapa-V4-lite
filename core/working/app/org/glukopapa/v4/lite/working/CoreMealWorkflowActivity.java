package org.glukopapa.v4.lite.working;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.Executors;

public final class CoreMealWorkflowActivity extends Activity {
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private TextView status;
    private LinearLayout rows;
    private Button clearSelection, openReview, openFact;
    private PlanFactContext reviewedPlan;
    private SessionReviewStore.Plan selectedReviewPlan;
    private LinearLayout review;
    private boolean reviewRequested;
    private boolean selectionCleared;
    private long generation;
    static byte[] stamp(PrivateMealPlan.Snapshot snapshot)throws IOException{
        try{
            var bytes=new java.io.ByteArrayOutputStream();
            try(var out=new java.io.DataOutputStream(bytes)){
                boolean includesDirect=snapshot.rows().stream().anyMatch(row->row.direct()!=null);
                out.writeInt(includesDirect?0x51313733:0x51313732); // Keep the unchanged measured-only format.
                out.writeLong(snapshot.revision());out.writeShort(snapshot.rows().size());
                for(var row:snapshot.rows()){
                    var direct=row.direct();
                    if(includesDirect)out.writeByte(direct==null?0:1);
                    if(direct!=null){
                        out.writeUTF(row.label());
                        writeOptional(out,direct.carbs());writeOptional(out,direct.protein());
                        writeOptional(out,direct.fat());writeOptional(out,direct.kcal());
                        continue;
                    }
                    out.writeUTF(row.label());out.writeUTF(row.unit().name());out.writeUTF(row.quantity().toPlainString());
                    var ref=row.catalog();
                    out.writeByte(ref==null?0:ref.archived()?2:1);
                    if(ref!=null){out.writeUTF(ref.id());out.writeLong(ref.revision());out.writeUTF(ref.source());}
                }
            }
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        }
        catch(NoSuchAlgorithmException unavailable){throw new IOException("Digest unavailable",unavailable);}
    }
    private static void writeOptional(java.io.DataOutputStream out,java.math.BigDecimal value)throws IOException{
        out.writeBoolean(value!=null);
        if(value!=null)out.writeUTF(value.toPlainString());
    }
    static long activeEpoch(Activity context){
        if(!WorkLedgerMode.canStart(context)||!new WorkingOwnerState(context).ready())return -1;
        try(var ledger=new CoreFactLedger(context)){
            var head=ledger.head(WorkingOwnerState.PROFILE);
            return head==null?-1:head.epoch();
        }catch(RuntimeException unavailable){return -1;}
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        if(!WorkLedgerMode.canStart(this)||!new WorkingOwnerState(this).ready()){finish();return;}
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var insets=i.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(insets.left+pad,insets.top+pad,insets.right+pad,insets.bottom+pad);return i;
        });
        line(box,"Инсулин и приём пищи").setTextSize(23);
        line(box,"1. План еды");
        status=line(box,"");
        selectionCleared=b!=null && b.getBoolean("q17-selection-cleared");
        clearSelection=new Button(this);
        clearSelection.setText("Снять выбор плана");
        clearSelection.setEnabled(false);
        clearSelection.setOnClickListener(v->{
            try{
                synchronized(PrivateMealPlan.FACT_CONTEXT_FENCE){
                if(selectedReviewPlan!=null){
                    var store=new SessionReviewStore(this);
                    var saved=store.reopen(selectedReviewPlan);
                    if(saved!=null&&!store.cancel(saved))throw new IllegalStateException("Review changed");
                }
                }
            }catch(RuntimeException failed){status.setText("Не удалось отменить сохранённый просмотр.");return;}
            clearChosenDraft();
        });
        box.addView(clearSelection);
        openReview=new Button(this);
        openReview.setText("Проверить данные плана");
        openReview.setEnabled(false);
        openReview.setOnClickListener(v->{reviewRequested=true; refreshSelection();});
        box.addView(openReview);
        openFact=new Button(this);
        openFact.setText("Записать съеденное по этому плану");
        openFact.setFilterTouchesWhenObscured(true);
        openFact.setEnabled(false);
        openFact.setOnClickListener(v->{
            var context=reviewedPlan;
            if(!hasWindowFocus() || context==null)return;
            try{
                synchronized(PrivateMealPlan.FACT_CONTEXT_FENCE){
                    if(!context.matches(this))return;
                    var pinned=new SessionReviewStore(this).reopen(new SessionReviewStore.Plan(
                        WorkingOwnerState.PROFILE,context.epoch(),context.revision(),context.digest()));
                    if(pinned!=null)startActivity(context.launch(this).putExtra("q17-review",
                        pinned.session().toString()+":"+pinned.request()));
                    else status.setText("Сохранённый просмотр недоступен. Проверьте план заново.");
                }
            }catch(RuntimeException refused){status.setText("Не удалось открыть сохранённый просмотр.");}
        });
        box.addView(openFact);
        review=new LinearLayout(this);review.setOrientation(LinearLayout.VERTICAL);box.addView(review);
        rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);box.addView(rows);
        var edit=new Button(this);edit.setText("Открыть черновик плана");box.addView(edit);
        edit.setOnClickListener(v->startActivity(new Intent(this,CoreMealPlanActivity.class)));
        line(box,"Этот экран не создаёт запись в журнале.");
        var sc=new ScrollView(this);sc.addView(box);setContentView(sc);box.requestApplyInsets();
    }
    @Override protected void onResume(){
        super.onResume();
        refreshSelection();
    }
    private void refreshSelection(){
        if(rows==null||isFinishing())return;
        long ticket=++generation;
        if(selectionCleared){clearChosenDraft();return;}
        long rev=getIntent().getLongExtra("draft-revision",0);
        byte[] expected=getIntent().getByteArrayExtra("draft-digest");
        long epoch=getIntent().getLongExtra("draft-epoch",-1);
        rows.removeAllViews();
        review.removeAllViews();
        openReview.setEnabled(false);
        reviewedPlan=null;selectedReviewPlan=null;if(openFact!=null)openFact.setEnabled(false);
        boolean hasSelection=getIntent().hasExtra("draft-revision") || getIntent().hasExtra("draft-digest") || getIntent().hasExtra("draft-epoch");
        clearSelection.setEnabled(hasSelection);
        if(!hasSelection){
            status.setText("Выберите сохранённый черновик в плане еды.");
            return;
        }
        status.setText("Проверяю сохранённый черновик…");
        final boolean includeReview=reviewRequested;
        io.execute(()->{
            PrivateMealPlan.Snapshot checked=null;
            String composition="Состав плана недоступен.";
            if(epoch>=0 && activeEpoch(this)==epoch)try(var db=new PrivateMealPlan(this,WorkingOwnerState.PROFILE)){
                var snapshot=db.load();
                if(rev>0 && expected!=null && expected.length==32 && !snapshot.rows().isEmpty() &&
                    snapshot.revision()==rev && MessageDigest.isEqual(expected,stamp(snapshot)) && activeEpoch(this)==epoch){
                    if(includeReview){
                        try(var catalog=new org.glukopapa.v4.lite.plate.PrivateManualCatalog(this,WorkingOwnerState.PROFILE)){
                            composition=PlannedNutrition.read(snapshot,catalog::exact,true);
                        }catch(RuntimeException unavailable){}
                    }
                    if(db.load().equals(snapshot)&&activeEpoch(this)==epoch)checked=snapshot;
                }
            }catch(IOException | RuntimeException ignored){}
            var view=checked;
            var verifiedComposition=composition;
            runOnUiThread(()->{
                if(ticket!=generation||isDestroyed()||isFinishing())return;
                if(view==null || activeEpoch(this)!=epoch){
                    status.setText("Черновик изменился или недоступен. Откройте первый шаг из актуального плана.");
                    return;
                }
                status.setText("Сохранённый черновик плана");
                for(var r:view.rows())line(rows,r.caption());
                openReview.setEnabled(true);
                var exactContext=new PlanFactContext(epoch,rev,java.util.HexFormat.of().formatHex(expected));
                selectedReviewPlan=new SessionReviewStore.Plan(WorkingOwnerState.PROFILE,epoch,rev,exactContext.digest());
                if(reviewRequested){
                    boolean resumed=false;
                    boolean hasExactSession=false;
                    try{
                        synchronized(PrivateMealPlan.FACT_CONTEXT_FENCE){
                            if(!exactContext.matches(this)){
                                status.setText("Черновик изменился. Откройте актуальный план.");
                                openReview.setEnabled(false);
                                return;
                            }
                            var store=new SessionReviewStore(this);
                            var saved=store.reopen(selectedReviewPlan);
                            resumed=saved!=null;
                            hasExactSession=saved!=null||store.beginVerified(selectedReviewPlan)!=null;
                            if(!hasExactSession)
                                status.setText("Черновик проверен. Предыдущий сохранённый просмотр не открыт.");
                        }
                    }catch(RuntimeException unavailable){status.setText("Черновик проверен. Сохранённый просмотр недоступен.");}
                    reviewedPlan=hasExactSession?exactContext:null;
                    openFact.setEnabled(hasExactSession);
                    var heading=line(review,"Данные перед расчётом");
                    heading.setTextSize(19);
                    if(resumed)heading.setContentDescription("Данные перед расчётом. Сохранённый просмотр восстановлен.");
                    line(review,"Ревизия плана: "+view.revision()+" · строк: "+view.rows().size());
                    line(review,verifiedComposition);
                    line(review,"Расчёт недоступен. Доза не рассчитана, таймер не запущен.");
                }
            });
        });
    }
    private void clearChosenDraft(){
        selectionCleared=true;
        selectedReviewPlan=null;
        reviewRequested=false;
        review.removeAllViews();
        openReview.setEnabled(false);
        reviewedPlan=null;if(openFact!=null)openFact.setEnabled(false);
        generation++; // An already queued verification must not repaint cancelled rows.
        getIntent().removeExtra("draft-revision");
        getIntent().removeExtra("draft-digest");
        getIntent().removeExtra("draft-epoch");
        rows.removeAllViews();
        clearSelection.setEnabled(false);
        status.setText("Выбор плана снят. Черновик сохранён.");
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putBoolean("q17-selection-cleared",selectionCleared);
    }
    @Override protected void onStop(){generation++;reviewRequested=false;reviewedPlan=null;openFact.setEnabled(false);super.onStop();}
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
    private TextView line(LinearLayout parent,String text){var v=new TextView(this);v.setText(text);parent.addView(v);return v;}
}