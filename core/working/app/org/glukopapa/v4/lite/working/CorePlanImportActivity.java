package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.plate.WholePortionPlan;

public final class CorePlanImportActivity extends Activity {
    private static final int OPEN=72, CREATE=73;
    private static final String PROFILE="local-owner";
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private boolean busy;
    private int next;
    private TextView status;
    private EditText phrase;
    private Button pick,confirm,export,inspect;
    private byte[] pendingExport;
    private WholePortionPlan.Snapshot staged;
    private long stagedEpoch=-1;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(!WorkLedgerMode.canStart(this)||!new WorkingOwnerState(this).ready()){finish();return;}
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setOnApplyWindowInsetsListener((v,i)->{var insets=i.getInsets(android.view.WindowInsets.Type.systemBars());v.setPadding(24+insets.left,24+insets.top,24+insets.right,24+insets.bottom);return i;});
        var title=new TextView(this);title.setText("Резервная копия черновика");box.addView(title);
        phrase=new EditText(this);phrase.setHint("Фраза файла");phrase.setContentDescription("Фраза файла");
        phrase.setSaveEnabled(false);phrase.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        phrase.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        phrase.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});box.addView(phrase);
        status=new TextView(this);box.addView(status);
        pick=new Button(this);pick.setText("Выбрать файл плана");box.addView(pick);
        inspect=new Button(this);inspect.setText("Посмотреть строки из копии");box.addView(inspect);inspect.setEnabled(false);
        inspect.setFilterTouchesWhenObscured(true);inspect.setOnClickListener(v->inspect());
        confirm=new Button(this);confirm.setText("Восстановить черновик");box.addView(confirm);confirm.setEnabled(false);
        export=new Button(this);export.setText("Сохранить файл плана");box.addView(export);
        export.setFilterTouchesWhenObscured(true);export.setOnClickListener(v->prepareExport());
        pick.setFilterTouchesWhenObscured(true);confirm.setFilterTouchesWhenObscured(true);
        pick.setOnClickListener(v->choose());confirm.setOnClickListener(v->commit());
        setContentView(box);box.requestApplyInsets();
    }
    private void choose(){
        if(busy||next!=0)return;
        if(phrase.length()<12){status.setText("Введите не менее 12 символов.");return;}
        clearStaged();
        next=OPEN;
        try{
            var i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(i,next);
        }catch(android.content.ActivityNotFoundException e){next=0;status.setText("Системный выбор файла недоступен.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=next||request==0)return;
        next=0;
        if(request==CREATE){finishExport(result,data);return;}
        var text=phrase.getText();
        char[] pass=new char[text.length()];text.getChars(0,text.length(),pass,0);text.clear();
        if(result!=RESULT_OK||data==null||data.getData()==null||!"content".equals(data.getData().getScheme())){
            Arrays.fill(pass,'\0');status.setText("Выбор отменён.");return;
        }
        var uri=data.getData();
        long sourceEpoch=CoreMealWorkflowActivity.activeEpoch(this);
        if(sourceEpoch<0){Arrays.fill(pass,'\0');status.setText("Профиль недоступен.");return;}
        setBusy(true);
        io.execute(()->{
            byte[] plain=null,packed=null; WholePortionPlan.Snapshot preview=null;boolean ok=false;
            try {
                try(InputStream in=getContentResolver().openInputStream(uri)){packed=PlanBackupEnvelope.readPacked(in);}
                plain=PlanBackupEnvelope.unpack(packed,pass);preview=WholePortionPlan.decode(plain);
                ok=true;
            }catch(IOException | RuntimeException ignored) {
                // Do not log file content, location or passphrase.
            }finally{
                Arrays.fill(pass,'\0');
                if(plain!=null)Arrays.fill(plain,(byte)0);
                if(packed!=null)Arrays.fill(packed,(byte)0);
            }
            boolean good=ok;var resultPreview=preview;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                setBusy(false);
                boolean same=good&&CoreMealWorkflowActivity.activeEpoch(this)==sourceEpoch;
                staged=same?resultPreview:null;stagedEpoch=same?sourceEpoch:-1;
                confirm.setEnabled(staged!=null && !staged.legacy().plan().absent());
                inspect.setEnabled(staged!=null);
                status.setText(!same?"Файл или фраза не подтверждены. План не изменён.":
                    "Файл проверен. Строк в черновике: "+(staged.legacy().plan().rows().size()+staged.portions().size())+". План ещё не изменён."
                    +(staged.legacy().archivedOrigins().isEmpty()?"":" Источники из копии не будут связаны с локальным каталогом."));
            });
        });
    }
    private void clearStaged(){
        staged=null;stagedEpoch=-1;confirm.setEnabled(false);inspect.setEnabled(false);
    }
    private void inspect(){
        var copy=staged;
        if(busy||copy==null)return;
        if(stagedEpoch<0||CoreMealWorkflowActivity.activeEpoch(this)!=stagedEpoch){
            clearStaged();status.setText("Профиль изменился. План не изменён.");return;
        }
        var legacy=copy.legacy();
        var direct=new java.util.HashMap<Integer,WholePortionPlan.WholePortion>();
        for(var row:copy.portions())direct.put(row.slot(),row);
        var origins=new java.util.HashMap<Integer,String>();
        for(var ref:legacy.archivedOrigins())origins.put(ref.row(),ref.declaredSource()+" · версия "+ref.originalRevision());
        var display=new StringBuilder();
        int ordinary=0, count=legacy.plan().rows().size()+direct.size();
        for(int slot=0;slot<count;slot++){
            if(slot>0)display.append('\n');
            display.append(slot+1).append(". ");
            var whole=direct.get(slot);
            if(whole!=null){
                display.append(whole.label()).append(" · БЖУ всей порции");
            }else{
                var row=legacy.plan().rows().get(ordinary);
                display.append(row.label()).append(" · ").append(row.quantity().toPlainString())
                       .append(row.unit()==org.glukopapa.v4.lite.plate.PortionLedger.Unit.G?" г":" мл");
                var origin=origins.get(ordinary++);
                if(origin!=null)display.append(" · из копии, без связи с каталогом · ").append(origin);
            }
        }
        new android.app.AlertDialog.Builder(this).setTitle("Строки из копии")
            .setMessage(count==0?"В копии нет строк.":display.toString())
            .setPositiveButton("Закрыть",null).show();
    }
    private void commit(){
        var selected=staged;long epoch=stagedEpoch;
        if(busy||selected==null||selected.legacy().plan().absent()||!WorkLedgerMode.canStart(this))return;
        if(!getSharedPreferences("working-owner",MODE_PRIVATE).getBoolean("ownerConfigured",false))return;
        clearStaged();setBusy(true);
        io.execute(()->{
            boolean good=false;
            try(var db=new PrivateMealPlan(this,PROFILE)){
                if(epoch>=0&&CoreMealWorkflowActivity.activeEpoch(this)==epoch){db.importMixedPlan(selected);good=true;}
            }
            catch(RuntimeException ignored){}
            boolean saved=good;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;setBusy(false);
                status.setText(saved?"Черновик восстановлен.":"Импорт отклонён: существующий план не изменён.");
            });
        });
    }
    private void prepareExport(){
        if(busy||next!=0||!new WorkingOwnerState(this).ready())return;
        if(phrase.length()<12){status.setText("Введите не менее 12 символов.");return;}
        staged=null;confirm.setEnabled(false);
        var text=phrase.getText();
        char[] pass=new char[text.length()];text.getChars(0,text.length(),pass,0);text.clear();
        setBusy(true);
        io.execute(()->{
            byte[] plain=null,packed=null;
            try(var db=new PrivateMealPlan(this,PROFILE)){
                var snapshot=db.exportMixedPlan();
                if(!snapshot.legacy().plan().absent()){
                    plain=WholePortionPlan.encode(snapshot);packed=PlanBackupEnvelope.pack(plain,pass);
                }
            }catch(IOException | RuntimeException ignored){}
            finally{Arrays.fill(pass,'\0');if(plain!=null)Arrays.fill(plain,(byte)0);}
            byte[] output=packed;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing()){if(output!=null)Arrays.fill(output,(byte)0);return;}
                if(output==null){setBusy(false);status.setText("Нет сохранённого черновика или копию создать не удалось.");return;}
                pendingExport=output;next=CREATE;
                try{
                    var intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"Glucopapa-Draft.gpplan");
                    startActivityForResult(intent,CREATE);
                }catch(android.content.ActivityNotFoundException unavailable){
                    next=0;Arrays.fill(pendingExport,(byte)0);pendingExport=null;setBusy(false);
                    status.setText("Системное сохранение файла недоступно.");
                }
            });
        });
    }
    private void finishExport(int result,Intent data){
        byte[] sealed=pendingExport;pendingExport=null;
        if(sealed==null || result!=RESULT_OK || data==null || data.getData()==null || !"content".equals(data.getData().getScheme())){
            if(sealed!=null)Arrays.fill(sealed,(byte)0);
            setBusy(false);status.setText("Сохранение отменено.");return;
        }
        var uri=data.getData();
        io.execute(()->{
            boolean good=false;byte[] check=null;
            try{
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Document unavailable");
                    out.write(sealed);out.flush();
                }
                try(InputStream in=getContentResolver().openInputStream(uri)){check=PlanBackupEnvelope.readPacked(in);}
                good=Arrays.equals(sealed,check);
            }catch(IOException | RuntimeException ignored){}
            finally{Arrays.fill(sealed,(byte)0);if(check!=null)Arrays.fill(check,(byte)0);}
            boolean confirmed=good;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;setBusy(false);
                status.setText(confirmed?"Копия черновика сохранена и проверена.":"Сохранение не подтверждено. Проверьте файл или выберите другое место.");
            });
        });
    }
    private void setBusy(boolean next){busy=next;pick.setEnabled(!next);phrase.setEnabled(!next);export.setEnabled(!next);}
    @Override protected void onDestroy(){staged=null;if(pendingExport!=null){Arrays.fill(pendingExport,(byte)0);pendingExport=null;}io.shutdown();super.onDestroy();}
}
