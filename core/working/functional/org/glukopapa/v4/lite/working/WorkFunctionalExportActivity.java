package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.system.Os;
import android.system.OsConstants;
import android.text.InputFilter;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.Executors;

/** Owner-local V2 export and authenticated review. Never imports or changes the live journal. */
public final class WorkFunctionalExportActivity extends Activity {
    static final String TITLE="Зашифрованная копия журнала";
    private static final String FILE_NAME="Glucopapa-journal.gp4w";
    private static final int CREATE=94, OPEN_REVIEW=95;
    private static final String EXTERNAL_DOCUMENTS="com.android.externalstorage.documents";
    private static final String DOWNLOAD_DOCUMENTS="com.android.providers.downloads.documents";
    private static final long PICKER_TTL_MILLIS=120_000;
    private static final int GRANTS=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private enum Phase { IDLE, PREPARING, CHOOSING, WRITING, PICK_REVIEW, READING }
    private record Prepared(long ticket,long pickedFrom,WorkingCorrectionProjection.Scope scope,byte[] bytes) {
        boolean expired(){
            long now=SystemClock.elapsedRealtime();
            return now<pickedFrom || now-pickedFrom>=PICKER_TTL_MILLIS;
        }
        void wipe(){Arrays.fill(bytes,(byte)0);}
    }

    private final java.util.concurrent.ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private WorkingOwnerState owner;
    private TextView status;
    private Button export,review;
    private Uri reviewFile;
    private long reviewStarted;
    private AlertDialog dialog;
    private Prepared prepared;
    private Uri chosen;
    private Phase phase=Phase.IDLE;
    private boolean resumed;
    private volatile boolean alive=true;
    private volatile long generation;
    private final Runnable expireReview=()->{
        if(phase==Phase.PICK_REVIEW){
            if(dialog!=null)dialog.dismiss();
            finishStep("Срок проверки истёк. Журнал не изменён.");
        }
    };
    private final Runnable expire=()->{
        if(phase==Phase.CHOOSING && prepared!=null){
            clearChooser();
            finishStep("Срок выбора места истёк. Данные в выбранный файл не записаны.");
        }
    };

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        owner=new WorkingOwnerState(this);
        if(!ownerReady()){finish();return;}
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        var panel=column();
        int pad=Math.round(20*getResources().getDisplayMetrics().density);
        panel.setOnApplyWindowInsetsListener((v,insets)->{
            var bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return insets;
        });
        var title=new TextView(this);title.setText(TITLE);title.setTextSize(22);title.setAccessibilityHeading(true);panel.addView(title);
        var note=new TextView(this);
        note.setText("Файл содержит подтверждённые записи журнала, поправки и квитанции. Данные xDrip и каталог продуктов в копию не входят. Копия сохраняется только в локальную память Android. Восстановление здесь недоступно. Сохраните фразу отдельно: без неё копию не открыть.");
        panel.addView(note);
        export=new Button(this);export.setText("Сохранить зашифрованную копию");
        export.setFilterTouchesWhenObscured(true);export.setOnClickListener(v->askPassphrase());panel.addView(export);
        review=new Button(this);review.setText("Проверить существующую копию");
        review.setFilterTouchesWhenObscured(true);review.setOnClickListener(v->pickReview());panel.addView(review);
        status=new TextView(this);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);panel.addView(status);
        var scroll=new ScrollView(this);scroll.addView(panel);setContentView(scroll);panel.requestApplyInsets();
        finishStep("Выберите фразу и место для копии.");
    }

    private LinearLayout column(){var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);return panel;}
    private boolean ownerReady(){
        if(!alive || !WorkLedgerMode.functional() || !WorkLedgerMode.canStart(this) || owner==null)return false;
        try{return owner.ready();}
        catch(RuntimeException unavailable){return false;}
    }
    private boolean stepActive(long expected){return generation==expected && ownerReady();}
    private boolean visible(){return resumed && hasWindowFocus() && !isFinishing() && !isDestroyed();}
    private void show(String value){if(alive && status!=null)status.setText(value);}
    private void finishStep(String value){
        phase=Phase.IDLE;reviewFile=null;main.removeCallbacks(expireReview);show(value);
        var allowed=ownerReady();if(export!=null)export.setEnabled(allowed);if(review!=null)review.setEnabled(allowed);
    }
    private boolean reviewFresh(){
        var now=SystemClock.elapsedRealtime();
        return now>=reviewStarted && now-reviewStarted<PICKER_TTL_MILLIS;
    }
    private void pickReview(){
        if(!visible()||!ownerReady()||phase!=Phase.IDLE||dialog!=null)return;
        ++generation;reviewStarted=SystemClock.elapsedRealtime();phase=Phase.PICK_REVIEW;
        export.setEnabled(false);review.setEnabled(false);main.postDelayed(expireReview,PICKER_TTL_MILLIS);
        show("Выберите сохранённую копию в локальной памяти.");
        try{
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),OPEN_REVIEW);
        }catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            finishStep("Системный выбор файла недоступен. Журнал не изменён.");
        }
    }
    private void maybeAskReview(){
        if(phase!=Phase.PICK_REVIEW||reviewFile==null||dialog!=null||!visible())return;
        var uri=reviewFile;var ticket=generation;reviewFile=null;
        int read=Intent.FLAG_GRANT_READ_URI_PERMISSION;
        if(!stepActive(ticket)||!reviewFresh()||!validLocalDocument(uri,read)){
            finishStep("Копия недоступна. Журнал не изменён.");return;
        }
        var panel=column();var phrase=password("Фраза копии");panel.addView(phrase);
        var d=new AlertDialog.Builder(this).setTitle("Проверить копию без восстановления").setView(panel)
            .setNegativeButton("Отмена",null).setPositiveButton("Проверить",null).create();
        dialog=d;
        d.setOnDismissListener(unused->{
            phrase.getText().clear();if(dialog==d)dialog=null;
            if(phase==Phase.PICK_REVIEW&&generation==ticket)finishStep("Проверка отменена. Журнал не изменён.");
        });
        if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
        var go=d.getButton(AlertDialog.BUTTON_POSITIVE);go.setFilterTouchesWhenObscured(true);
        go.setOnTouchListener((v,event)->(event.getFlags()
            &(MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        go.setOnClickListener(v->{
            if(dialog!=d||d.getWindow()==null||!d.getWindow().getDecorView().hasWindowFocus()
                ||!resumed||!stepActive(ticket)||!reviewFresh()||phase!=Phase.PICK_REVIEW)return;
            var input=phrase.getText();
            if(input.length()<12||input.length()>256){phrase.setError("Введите от 12 до 256 символов.");return;}
            var secret=new char[input.length()];input.getChars(0,secret.length,secret,0);
            phase=Phase.READING;main.removeCallbacks(expireReview);d.dismiss();show("Проверяю копию, не меняя журнал…");
            try{io.execute(()->checkArchive(ticket,uri,secret));}
            catch(java.util.concurrent.RejectedExecutionException unavailable){
                Arrays.fill(secret,'\u0000');finishStep("Не удалось проверить копию. Журнал не изменён.");
            }
        });
    }
    private void checkArchive(long ticket,Uri uri,char[] secret){
        int read=Intent.FLAG_GRANT_READ_URI_PERMISSION;
        String message;byte[] packed=null;
        try(var db=openExisting(requireExisting(ticket),SQLiteDatabase.OPEN_READONLY,null)){
            if(!reviewFresh()||!validLocalDocument(uri,read))throw new IOException("Review access unavailable");
            var original=reviewTarget(db,ticket);
            var descriptor=getContentResolver().openFileDescriptor(uri,"r");
            if(descriptor==null)throw new IOException("Review file missing");
            try(var in=new ParcelFileDescriptor.AutoCloseInputStream(descriptor)){
                var stat=Os.fstat(descriptor.getFileDescriptor());
                if(!OsConstants.S_ISREG(stat.st_mode)||stat.st_size<1||stat.st_size>WorkingBackupEnvelope.MAX_PACKED)
                    throw new IOException("Unsupported review file");
                packed=in.readNBytes(Math.toIntExact(stat.st_size)+1);
                var after=Os.fstat(descriptor.getFileDescriptor());
                if(packed.length!=stat.st_size || !OsConstants.S_ISREG(after.st_mode)
                    || after.st_dev!=stat.st_dev || after.st_ino!=stat.st_ino || after.st_size!=stat.st_size
                    || after.st_mtim.tv_sec!=stat.st_mtim.tv_sec || after.st_mtim.tv_nsec!=stat.st_mtim.tv_nsec
                    || after.st_ctim.tv_sec!=stat.st_ctim.tv_sec || after.st_ctim.tv_nsec!=stat.st_ctim.tv_nsec)
                    throw new IOException("Archive changed during review");
            }
            if(!stepActive(ticket))throw new IOException("Review owner changed");
            new WorkingCorrectionExport(this).verifyCopy(db,packed,original.scope().profile(),secret);
            if(!original.equals(reviewTarget(db,ticket)))throw new IOException("Journal changed during review");
            message="Копия проверена. Журнал не изменён. "+(original.hasEntries()
                ?"Текущий журнал содержит записи.":"Текущий журнал пуст.");
        }catch(IOException|android.system.ErrnoException|RuntimeException rejected){
            message="Копия не подтверждена. Проверьте фразу или файл. Журнал не изменён.";
        }finally{
            Arrays.fill(secret,'\u0000');if(packed!=null)Arrays.fill(packed,(byte)0);
        }
        final var result=message;
        runOnUiThread(()->{if(stepActive(ticket)&&phase==Phase.READING&&visible())finishStep(result);
            else if(stepActive(ticket)&&phase==Phase.READING)finishStep("Проверка не подтверждена. Журнал не изменён.");});
    }
    private void clearChooser(){
        main.removeCallbacks(expire);
        if(prepared!=null){prepared.wipe();prepared=null;}
        chosen=null;
    }

    private EditText password(String label){
        var edit=new EditText(this);edit.setHint(label);edit.setContentDescription(label);
        edit.setSingleLine();edit.setSaveEnabled(false);edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        edit.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        return edit;
    }

    private void askPassphrase(){
        if(!visible() || !ownerReady() || phase!=Phase.IDLE || dialog!=null)return;
        var panel=column();
        var first=password("Фраза копии");var repeat=password("Повторите фразу копии");
        panel.addView(first);panel.addView(repeat);
        var d=new AlertDialog.Builder(this).setTitle("Защитить копию журнала").setView(panel)
            .setNegativeButton("Отмена",null).setPositiveButton("Подготовить копию",null).create();
        dialog=d;
        d.setOnDismissListener(unused->{
            first.getText().clear();repeat.getText().clear();
            if(dialog==d)dialog=null;
        });
        if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
        var go=d.getButton(AlertDialog.BUTTON_POSITIVE);
        go.setFilterTouchesWhenObscured(true);
        go.setOnTouchListener((v,event)->
            (event.getFlags()&(MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0);
        go.setOnClickListener(v->{
            if(dialog!=d || !d.isShowing() || d.getWindow()==null || !d.getWindow().getDecorView().hasWindowFocus()
                || !resumed || isFinishing() || !ownerReady() || phase!=Phase.IDLE)return;
            var x=first.getText();var y=repeat.getText();
            if(x.length()<12 || x.length()>256){first.setError("Введите от 12 до 256 символов.");return;}
            int different=x.length()^y.length();
            for(int i=0;i<Math.min(x.length(),y.length());i++)different|=x.charAt(i)^y.charAt(i);
            if(different!=0){repeat.setError("Фразы не совпадают.");return;}
            var phrase=new char[x.length()];x.getChars(0,phrase.length,phrase,0);
            d.dismiss();prepare(phrase);
        });
    }

    private File requireExisting(long ticket)throws IOException{
        var file=getDatabasePath(CoreFactLedger.DB);
        if(!stepActive(ticket) || !Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Owner journal unavailable");
        return file;
    }

    private static SQLiteDatabase openExisting(File path,int flags,String journalMode) {
        var params=new SQLiteDatabase.OpenParams.Builder()
            .setOpenFlags(flags|SQLiteDatabase.NO_LOCALIZED_COLLATORS)
            .setErrorHandler(corrupt->{ /* Never delete or recreate the owner's database on this path. */ });
        if(journalMode!=null)params.setJournalMode(journalMode);
        if("WAL".equals(journalMode))params.addOpenFlags(SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING);
        return SQLiteDatabase.openDatabase(path,params.build());
    }

    private SQLiteDatabase snapshotSource(long ticket)throws IOException{
        final String mode;
        try(var probe=openExisting(requireExisting(ticket),SQLiteDatabase.OPEN_READONLY,null)){
            if(probe.getVersion()!=2)throw new IOException("Owner V2 journal required");
            try(var cursor=probe.rawQuery("PRAGMA journal_mode",null)){
                if(!cursor.moveToFirst())throw new IOException("Journal mode unavailable");
                mode=switch(cursor.getString(0)){
                    case "wal" -> "WAL";case "delete" -> "DELETE";case "truncate" -> "TRUNCATE";case "persist" -> "PERSIST";
                    default -> throw new IOException("Unsupported journal mode");
                };
            }
        }
        // Android treats VACUUM INTO as a write-class SQL statement even though it only writes the copy.
        // With no CREATE flag or SQLiteOpenHelper this connection cannot create, migrate, or restore the source.
        return openExisting(requireExisting(ticket),SQLiteDatabase.OPEN_READWRITE,mode);
    }

    private record ReviewTarget(WorkingCorrectionProjection.Scope scope,boolean hasEntries) {}

    private WorkingCorrectionProjection.Scope scope(SQLiteDatabase db,long ticket)throws IOException{
        if(!stepActive(ticket))throw new IOException("Owner snapshot unavailable");
        db.beginTransactionReadOnly();
        try{
            var checked=readScope(db,ticket);
            db.setTransactionSuccessful();
            return checked;
        }finally{db.endTransaction();}
    }

    // Observation of the live local journal, not of the selected file and not write permission.
    private ReviewTarget reviewTarget(SQLiteDatabase db,long ticket)throws IOException{
        if(!stepActive(ticket) || !db.isReadOnly())throw new IOException("Read-only review snapshot unavailable");
        db.beginTransactionReadOnly();
        try{
            var checked=readScope(db,ticket);
            final boolean hasEntries;
            try(var cursor=db.rawQuery(
                "SELECT EXISTS(SELECT 1 FROM core_fact LIMIT 1) "+
                "OR EXISTS(SELECT 1 FROM core_correction_event LIMIT 1) "+
                "OR EXISTS(SELECT 1 FROM core_correction_receipt LIMIT 1)",null)){
                if(!cursor.moveToFirst())throw new IOException("Journal contents unavailable");
                hasEntries=cursor.getInt(0)!=0;
            }
            if(!stepActive(ticket))throw new IOException("Owner snapshot unavailable");
            db.setTransactionSuccessful();
            return new ReviewTarget(checked,hasEntries);
        }finally{db.endTransaction();}
    }

    private WorkingCorrectionProjection.Scope readScope(SQLiteDatabase db,long ticket)throws IOException{
        if(db.getVersion()!=2)throw new IOException("Owner V2 journal required");
        long epoch,revision;
        var expected=WorkingOwnerState.PROFILE;
        try(var cursor=db.rawQuery("SELECT profile_id,epoch,revision FROM core_profile LIMIT 2",null)){
            if(!cursor.moveToFirst() || !expected.equals(cursor.getString(0)))throw new IOException("Owner profile unavailable");
            epoch=cursor.getLong(1);revision=cursor.getLong(2);
            if(cursor.moveToNext())throw new IOException("Owner profile unavailable");
        }
        long sequence=WorkingCorrectionPreview.correctionSequence(db,expected);
        if(!stepActive(ticket) || epoch<0 || epoch>CoreFactLedger.MAX_SAFE
            || revision<0 || revision>CoreFactLedger.MAX_SAFE || sequence<0 || sequence>CoreFactLedger.MAX_SAFE)
            throw new IOException("Owner snapshot unavailable");
        return new WorkingCorrectionProjection.Scope(expected,epoch,revision,sequence);
    }

    private void prepare(char[] phrase){
        long ticket=++generation;
        phase=Phase.PREPARING;export.setEnabled(false);review.setEnabled(false);show("Подготавливаю зашифрованную копию…");
        try{io.execute(()->{
            byte[] bytes=null;
            try(var db=snapshotSource(ticket)){
                var exact=scope(db,ticket);
                bytes=new WorkingCorrectionExport(this).create(db,exact.profile(),phrase);
                if(!exact.equals(scope(db,ticket)))throw new IOException("Journal changed");
                final var result=new Prepared(ticket,SystemClock.elapsedRealtime(),exact,bytes);
                runOnUiThread(()->chooseDestination(result));
                bytes=null; // UI now owns encrypted bytes.
            }catch(IOException|RuntimeException rejected){
                runOnUiThread(()->{if(alive && generation==ticket)finishStep("Не удалось создать копию. Журнал не изменён.");});
            }finally{
                Arrays.fill(phrase,'\u0000');
                if(bytes!=null)Arrays.fill(bytes,(byte)0);
            }
        });}catch(java.util.concurrent.RejectedExecutionException unavailable){
            Arrays.fill(phrase,'\u0000');finishStep("Не удалось создать копию. Журнал не изменён.");
        }
    }

    private void chooseDestination(Prepared result){
        if(!stepActive(result.ticket()) || phase!=Phase.PREPARING || !visible() || result.expired()){
            result.wipe();
            if(alive && generation==result.ticket())finishStep("Экспорт отменён. Журнал не изменён.");
            return;
        }
        prepared=result;phase=Phase.CHOOSING;
        main.postDelayed(expire,PICKER_TTL_MILLIS);
        var chooser=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/octet-stream").addFlags(GRANTS)
            .putExtra(Intent.EXTRA_LOCAL_ONLY,true).putExtra(Intent.EXTRA_TITLE,FILE_NAME);
        try{show("Выберите место для зашифрованного файла.");startActivityForResult(chooser,CREATE);}
        catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            clearChooser();finishStep("Системный выбор места недоступен.");
        }
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==OPEN_REVIEW&&phase==Phase.PICK_REVIEW){
            var uri=data==null?null:data.getData();
            if(result!=RESULT_OK||!reviewFresh()||!validLocalDocument(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)){
                finishStep("Копия не выбрана. Журнал не изменён.");return;
            }
            reviewFile=uri;maybeAskReview();return;
        }
        if(request!=CREATE || phase!=Phase.CHOOSING || prepared==null)return;
        Uri uri=data==null?null:data.getData();
        if(result!=RESULT_OK){clearChooser();finishStep("Экспорт отменён. Журнал не изменён.");return;}
        if(!stepActive(prepared.ticket()) || prepared.expired() || !validDestination(uri)){
            clearChooser();finishStep("Не удалось подтвердить место сохранения. Данные не записаны.");return;
        }
        chosen=uri;maybeWrite();
    }

    private boolean validDestination(Uri uri){return validLocalDocument(uri,GRANTS);}
    private boolean validLocalDocument(Uri uri,int grants){
        if(uri==null || !"content".equals(uri.getScheme()))return false;
        String authority=uri.getAuthority();
        final String expected;
        if(EXTERNAL_DOCUMENTS.equals(authority))expected="com.android.externalstorage";
        else if(DOWNLOAD_DOCUMENTS.equals(authority))expected="com.android.providers.downloads";
        else return false;
        try{
            var provider=getPackageManager().resolveContentProvider(authority,0);
            var app=provider==null?null:provider.applicationInfo;
            return provider!=null && provider.enabled && expected.equals(provider.packageName)
                && app!=null && app.enabled && expected.equals(app.packageName)
                && (app.flags&(ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0
                && DocumentsContract.isDocumentUri(this,uri)
                && checkUriPermission(uri,Process.myPid(),Process.myUid(),grants)==PackageManager.PERMISSION_GRANTED;
        }catch(RuntimeException unavailable){return false;}
    }

    private void maybeWrite(){
        if(phase!=Phase.CHOOSING || prepared==null || chosen==null || !visible())return;
        var value=prepared;var destination=chosen;
        prepared=null;clearChooser();phase=Phase.WRITING;show("Сохраняю и проверяю зашифрованный файл…");
        try{io.execute(()->writeVerified(value,destination));}
        catch(java.util.concurrent.RejectedExecutionException unavailable){
            value.wipe();finishStep("Копия не записана. Журнал не изменён.");
        }
    }

    private void writeVerified(Prepared value,Uri uri){
        boolean started=false;
        String result;
        try(var db=openExisting(requireExisting(value.ticket()),SQLiteDatabase.OPEN_READONLY,null)){
            if(value.expired() || !validDestination(uri))throw new IOException("Destination expired");
            if(!value.scope().equals(scope(db,value.ticket())))throw new IOException("Journal changed");
            // Do not truncate an existing nonempty destination. Reject providers that cannot return a regular file.
            try(var file=getContentResolver().openFileDescriptor(uri,"rw")){
                if(file==null)throw new IOException("Missing destination");
                var stat=Os.fstat(file.getFileDescriptor());
                if(!OsConstants.S_ISREG(stat.st_mode) || stat.st_size!=0)
                    throw new IOException("Destination not empty");
                if(value.expired() || !validDestination(uri) || !value.scope().equals(scope(db,value.ticket())))
                    throw new IOException("Export state changed");
                started=true;
                // dup lets the output stream own and close its descriptor without double-closing the original.
                try(var out=new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(file.getFileDescriptor()))){
                    out.write(value.bytes());out.flush();out.getFD().sync();
                }
            }
            try(var in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("Readback unavailable");
                var replay=in.readNBytes(value.bytes().length+1);
                try{if(!MessageDigest.isEqual(value.bytes(),replay))throw new IOException("Readback mismatch");}
                finally{Arrays.fill(replay,(byte)0);}
            }
            if(!value.scope().equals(scope(db,value.ticket())))throw new IOException("Journal changed during save");
            result="Зашифрованная копия сохранена и проверена.";
        }catch(IOException|android.system.ErrnoException|RuntimeException unavailable){
            result=started?"Не удалось подтвердить копию. Выбранный файл может быть неполным или содержать более ранний снимок. Журнал не изменён."
                :"Копия не записана. Выберите новый пустой файл в локальной памяти Android. Журнал не изменён.";
        }finally{value.wipe();}
        final var message=result;
        runOnUiThread(()->{if(alive && generation==value.ticket())finishStep(message);});
    }

    @Override protected void onResume(){super.onResume();resumed=true;maybeWrite();maybeAskReview();}
    @Override protected void onPause(){resumed=false;super.onPause();}
    @Override public void onWindowFocusChanged(boolean hasFocus){super.onWindowFocusChanged(hasFocus);if(hasFocus){maybeWrite();maybeAskReview();}}
    @Override protected void onStop(){
        if(dialog!=null)dialog.dismiss();
        if(phase==Phase.PREPARING){++generation;finishStep("Экспорт отменён. Журнал не изменён.");}
        if(phase==Phase.READING){++generation;finishStep("Проверка отменена. Журнал не изменён.");}
        // The system document picker is expected to move this activity offscreen.
        // During an actual write, suppress success if the owner leaves.
        if(phase==Phase.WRITING){
            ++generation;
            finishStep("Сохранение не подтверждено. Выбранный файл может быть неполным. Журнал не изменён.");
        }
        super.onStop();
    }
    @Override protected void onDestroy(){
        alive=false;++generation;
        if(dialog!=null)dialog.dismiss();
        clearChooser();reviewFile=null;main.removeCallbacks(expireReview);io.shutdown();super.onDestroy();
    }
}
