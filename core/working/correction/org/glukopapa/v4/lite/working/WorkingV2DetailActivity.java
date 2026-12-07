package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

/** Unexported in a disposable native UI trial; never shipped with the ordinary CORE. */
public final class WorkingV2DetailActivity extends Activity {
    static final String TRIAL="org.glukopapa.v4.lite.core.ledgerprobe", PROFILE="local-owner";
    private Journal store;
    private WorkingCorrectionPreview previews;
    private WorkingCorrectionWriter writes;
    private WorkingCorrectionProjection views;
    private WorkingCorrectionProjection.Scope scope;
    private WorkingCorrectionProjection.View selected;
    private AlertDialog active;
    TextView details, outcome;
    EditText amount;
    Button review;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!TRIAL.equals(getPackageName()) || !"ranchu".equals(android.os.Build.HARDWARE)
            || android.os.Build.VERSION.SDK_INT!=36){finish();return;}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        box.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        details=new TextView(this);box.addView(details);
        amount=new EditText(this);amount.setHint("Уточнённая порция");
        amount.setContentDescription("Уточнённая порция");amount.setSaveEnabled(false);
        amount.setSingleLine();amount.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});box.addView(amount);
        review=new Button(this);review.setText("Проверить поправку");review.setEnabled(false);
        review.setFilterTouchesWhenObscured(true);review.setOnClickListener(v->prepare());box.addView(review);
        outcome=new TextView(this);box.addView(outcome);
        setContentView(box);box.requestApplyInsets();
        try {
            store=new Journal(this);
            var d=store.getWritableDatabase();
            views=new WorkingCorrectionProjection(d,this::allowedProfile);
            previews=new WorkingCorrectionPreview(store::getWritableDatabase,this::allowedProfile,SystemClock::elapsedRealtime);
            writes=new WorkingCorrectionWriter(store::getWritableDatabase,previews);
        }catch(RuntimeException unavailable){outcome.setText("Журнал недоступен.");}
    }

    @Override protected void onResume(){super.onResume();render();}
    @Override protected void onPause(){
        if(active!=null){active.dismiss();active=null;}
        if(amount!=null)amount.getText().clear();
        if(details!=null)details.setText("");
        super.onPause();
    }
    @Override protected void onDestroy(){if(store!=null)store.close();super.onDestroy();}

    private String allowedProfile() {
        if(isFinishing() || isDestroyed() || store==null)return null;
        try(var q=store.getReadableDatabase().rawQuery("SELECT profile_id FROM core_profile LIMIT 2",null)){
            return q.moveToFirst() && PROFILE.equals(q.getString(0)) && !q.moveToNext()?PROFILE:null;
        }catch(RuntimeException unavailable){return null;}
    }

    private void render() {
        if(views==null || details==null)return;
        review.setEnabled(false);amount.setEnabled(false);selected=null;
        scope=views.open(PROFILE);
        if(scope==null){details.setText("Локальный журнал недоступен.");return;}
        try(var q=store.getReadableDatabase().rawQuery("SELECT fact_id FROM core_fact WHERE profile_id=? ORDER BY revision LIMIT 1",new String[]{PROFILE})){
            if(!q.moveToFirst()){details.setText("Записей нет.");return;}
            selected=views.read(scope,q.getString(0));
        }
        if(selected.original()==null || !(selected.original().payload() instanceof WorkingFactPayload.MealFact first)
            || first.meal().items().size()!=1){details.setText("Подтверждённая порция недоступна.");return;}
        var original=first.meal().items().get(0);
        String state="Исходная порция: "+text(original);
        if(selected.status()==WorkingCorrectionProjection.Status.AMENDED
             && selected.effective().payload() instanceof WorkingFactPayload.MealFact corrected && corrected.meal().items().size()==1)
            state+="\nИсправленная порция: "+text(corrected.meal().items().get(0));
        else if(selected.status()==WorkingCorrectionProjection.Status.VOIDED)state+="\nЗапись отменена; оригинал сохранён.";
        details.setText(state);
        boolean editable=selected.status()==WorkingCorrectionProjection.Status.ORIGINAL
            && first.meal().planId()==null && "manual".equals(original.source())
            && original.nutrients().carbsG()==null && original.nutrients().proteinG()==null
            && original.nutrients().fatG()==null && original.nutrients().kcal()==null;
        review.setEnabled(editable);amount.setEnabled(editable);
    }

    private static String text(FactCodec.MealLine row){return row.portion().toPlainString()+" "+(row.unit()==FactCodec.Unit.G?"г":"мл");}

    private void prepare() {
        if(!review.isEnabled() || active!=null || selected==null || scope==null)return;
        var again=views.read(scope,selected.original().factId());
        if(again.status()!=WorkingCorrectionProjection.Status.ORIGINAL){render();return;}
        var original=((WorkingFactPayload.MealFact)again.original().payload()).meal().items().get(0);
        WorkingCorrectionPreview.Preparation prepared;
        FactCodec.MealLine updated;
        try{
            String raw=amount.getText().toString().trim().replace(',','.');
            if(!raw.matches("[0-9]{1,8}(\\.[0-9]{1,4})?"))throw new IllegalArgumentException();
            var value=new BigDecimal(raw);
            if(value.compareTo(original.portion())==0)throw new IllegalArgumentException();
            updated=new FactCodec.MealLine(original.rowId(),original.productId(),original.source(),original.version(),
                original.unit(),value,original.nutrients());
            var request=new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,
                UUID.randomUUID().toString(),scope.epoch()),again.original().factId(),CorrectionCodec.Actor.M02,
                FactIntent.Kind.MEAL,1,CorrectionCodec.State.CONFIRMED,Instant.now(),again.original().when(),
                new CorrectionCodec.Meal(new FactCodec.Meal(List.of(updated),null)));
            prepared=previews.prepare(request);
        }catch(IllegalArgumentException invalid){outcome.setText("Введите другую записанную порцию.");return;}
        if(prepared.ticket()==null){outcome.setText("Предпросмотр устарел.");render();return;}
        var dialog=new AlertDialog.Builder(this).setTitle("Подтвердить исправление записи")
            .setMessage("Было: "+text(original)+". Станет: "+text(updated)+". Исходная запись останется в истории.")
            .setNegativeButton("Отмена",(d,w)->outcome.setText("Поправка отменена."))
            .setPositiveButton("Сохранить поправку",null).create();
        active=dialog;
        dialog.setOnDismissListener(d->{prepared.ticket().close();active=null;});
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        var commit=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        commit.setFilterTouchesWhenObscured(true);
        commit.setOnTouchListener((v,e)->(e.getFlags()&(MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        commit.setOnClickListener(v->{
            if(active!=dialog || !dialog.isShowing() || isFinishing() || isDestroyed())return;
            commit.setEnabled(false);
            var result=writes.confirmed(prepared.ticket());
            dialog.dismiss();amount.getText().clear();render();
            outcome.setText(result.code()==WorkingCorrectionWriter.Code.SAVED?"Поправка сохранена.":"Поправка не подтверждена.");
        });
    }

    private static final class Journal extends SQLiteOpenHelper {
        private final Context context;
        Journal(Context c){super(c.getApplicationContext(),CoreFactLedger.DB,null,2);context=c.getApplicationContext();}
        @Override public void onConfigure(SQLiteDatabase d){d.setForeignKeyConstraintsEnabled(true);}
        @Override public void onCreate(SQLiteDatabase d){throw new IllegalStateException("No existing trial journal");}
        @Override public void onUpgrade(SQLiteDatabase db,int from,int to){
            if(from!=1 || to!=2)throw new IllegalStateException("Migration not approved");
            try(var sql=context.getAssets().open(WorkingCorrectionMigration.ASSET)){WorkingCorrectionMigration.apply(db,sql);}
            catch(IOException e){throw new IllegalStateException("Migration unavailable",e);}
        }
    }
}
