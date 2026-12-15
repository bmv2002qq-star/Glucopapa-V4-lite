package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.Executors;
import org.glukopapa.v4.lite.plate.CatalogTransfer;
import org.glukopapa.v4.lite.plate.PrivateManualCatalog;

public final class CoreCatalogImportActivity extends Activity {
    private static final int OPEN=72;
    private static final String PROFILE="local-owner";
    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private boolean busy;
    private int next;
    private TextView status;
    private EditText phrase;
    private Button pick,confirm;
    private CatalogTransfer.Snapshot staged;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(!WorkLedgerMode.canStart(this)||!new WorkingOwnerState(this).ready()){finish();return;}
        var box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setOnApplyWindowInsetsListener((v,i)->{var insets=i.getInsets(android.view.WindowInsets.Type.systemBars());v.setPadding(24+insets.left,24+insets.top,24+insets.right,24+insets.bottom);return i;});
        var title=new TextView(this);title.setText("Импорт каталога");box.addView(title);
        phrase=new EditText(this);phrase.setHint("Фраза файла");phrase.setContentDescription("Фраза файла");
        phrase.setSaveEnabled(false);phrase.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        phrase.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        phrase.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});box.addView(phrase);
        status=new TextView(this);box.addView(status);
        pick=new Button(this);pick.setText("Выбрать файл каталога");box.addView(pick);
        confirm=new Button(this);confirm.setText("Импортировать в пустой каталог");box.addView(confirm);confirm.setEnabled(false);
        pick.setFilterTouchesWhenObscured(true);confirm.setFilterTouchesWhenObscured(true);
        pick.setOnClickListener(v->choose());confirm.setOnClickListener(v->commit());
        setContentView(box);box.requestApplyInsets();
    }
    private void choose(){
        if(busy||next!=0)return;
        if(phrase.length()<12){status.setText("Введите не менее 12 символов.");return;}
        staged=null;confirm.setEnabled(false);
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
        var text=phrase.getText();
        char[] pass=new char[text.length()];text.getChars(0,text.length(),pass,0);text.clear();
        if(result!=RESULT_OK||data==null||data.getData()==null||!"content".equals(data.getData().getScheme())){
            Arrays.fill(pass,'\0');status.setText("Выбор отменён.");return;
        }
        var uri=data.getData();
        setBusy(true);
        io.execute(()->{
            byte[] plain=null,packed=null; CatalogTransfer.Snapshot preview=null;boolean ok=false;
            try {
                try(InputStream in=getContentResolver().openInputStream(uri)){packed=CatalogBackupEnvelope.readPacked(in);}
                plain=CatalogBackupEnvelope.unpack(packed,pass);preview=CatalogTransfer.decode(plain);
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
                setBusy(false);staged=good?resultPreview:null;
                confirm.setEnabled(staged!=null && !staged.rows().isEmpty());
                status.setText(!good?"Файл или фраза не подтверждены. Каталог не изменён.":
                    "Файл проверен. Продуктов: "+staged.heads().size()+"; версий: "+staged.rows().size()+". Каталог ещё не изменён.");
            });
        });
    }
    private void commit(){
        var selected=staged;
        if(busy||selected==null||!WorkLedgerMode.canStart(this))return;
        if(!getSharedPreferences("working-owner",MODE_PRIVATE).getBoolean("ownerConfigured",false))return;
        staged=null;confirm.setEnabled(false);setBusy(true);
        io.execute(()->{
            boolean good=false;
            try(var db=new PrivateManualCatalog(this,PROFILE)){db.importIntoEmpty(selected);good=true;}
            catch(RuntimeException ignored){}
            boolean saved=good;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;setBusy(false);
                status.setText(saved?"Каталог импортирован.":"Импорт отклонён: каталог не изменён.");
            });
        });
    }
    private void setBusy(boolean next){busy=next;pick.setEnabled(!next);phrase.setEnabled(!next);}
    @Override protected void onDestroy(){staged=null;io.shutdown();super.onDestroy();}
}
