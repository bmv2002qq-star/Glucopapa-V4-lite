package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.util.AtomicFile;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;

/** Local owner notes only. No IPC, default therapeutic parameters, model consumption or archive import. */
final class WorkOwnerParameterNotes {
    private static final Object LOCK=new Object();
    private static final int LIMIT=256;
    private final AtomicFile file;
    private enum Illness {
        UNKNOWN("Болезнь: не указано"), NO("Болезнь: нет"), YES("Болезнь: есть");
        final String label;
        Illness(String label){this.label=label;}
    }
    private enum ActivityLevel {
        UNKNOWN("Активность: не указана"), USUAL("Активность: обычная"),
        ELEVATED("Активность: повышенная"), INTENSE("Активность: интенсивная");
        final String label;
        ActivityLevel(String label){this.label=label;}
    }
    private record OwnerContext(Illness illness,ActivityLevel activity) {}
    private static final OwnerContext EMPTY_CONTEXT=new OwnerContext(Illness.UNKNOWN,ActivityLevel.UNKNOWN);
    private record Values(String target,String carbRatio,String sensitivity,OwnerContext context){}
    private record Snapshot(long epoch,long revision,long savedAt,Values values){}
    /** Owner-local accounting only; never carries CGM, an inference, or an IPC grant. */
    private record AccountingCut(Snapshot notes,long factRevision,long correctionSequence){
        String caption(){
            return "Срез учёта: факты "+factRevision+" · поправки "+correctionSequence
                +" · настройки "+notes.revision()+". CGM в этот срез не входит.";
        }
    }
    private static final Values EMPTY=new Values("","","",EMPTY_CONTEXT);

    private WorkOwnerParameterNotes(Context context){
        file=new AtomicFile(new File(context.getNoBackupFilesDir(),"owner-parameter-notes.v1"));
    }
    private static String decimal(String raw){
        var text=raw.strip();
        if(text.isEmpty())return "";
        if(text.length()>20||!text.matches("[0-9]+([.,][0-9]{1,6})?"))
            throw new IllegalArgumentException("Decimal syntax");
        var value=new BigDecimal(text.replace(',','.'));
        if(value.signum()<=0)throw new IllegalArgumentException("Positive value required");
        return value.stripTrailingZeros().toPlainString();
    }
    private Snapshot load(long epoch)throws IOException{
        try(var in=file.openRead()){
            var bytes=in.readNBytes(LIMIT+1);
            if(bytes.length>LIMIT)throw new IOException("Oversized note");
            var t=new String(bytes,StandardCharsets.US_ASCII).split("\\|",-1);
            boolean old=t.length==7&&"v1".equals(t[0]);
            if(!old&&(t.length!=9||!"v2".equals(t[0])))throw new IOException("Unsupported note");
            var context=old?EMPTY_CONTEXT:new OwnerContext(Illness.valueOf(t[7]),ActivityLevel.valueOf(t[8]));
            long e=Long.parseLong(t[1]),n=Long.parseLong(t[2]),ts=Long.parseLong(t[3]);
            if(e<0||n<1||ts<1)throw new IOException("Invalid revision");
            var values=new Values(decimal(t[4]),decimal(t[5]),decimal(t[6]),context);
            if(e!=epoch)throw new IOException("Note belongs to an earlier ledger epoch");
            return new Snapshot(e,n,ts,values);
        }catch(FileNotFoundException missing){
            if(file.getBaseFile().exists())throw missing;
            return new Snapshot(epoch,0,0,EMPTY);
        }catch(IllegalArgumentException damaged){throw new IOException("Invalid local note",damaged);}
    }
    private static long activeEpoch(Activity activity)throws IOException{
        if(!WorkLedgerMode.functional()||!WorkLedgerMode.canStart(activity)||!new WorkingOwnerState(activity).ready())
            throw new IOException("Owner profile unavailable");
        try(var ledger=new CoreFactLedger(activity)){
            var head=ledger.head(WorkingOwnerState.PROFILE);
            if(head==null)throw new IOException("Owner profile unavailable");
            return head.epoch();
        }
    }
    private AccountingCut readAccountingCut(Activity activity)throws IOException{
        // Holding the notes lock through the ledger read rules out a mixed fact/settings cut.
        // The journal reader pins facts and corrections in one SQLite transaction.
        synchronized(LOCK){
            var owner=new WorkingOwnerState(activity);
            if(!WorkLedgerMode.functional()||!WorkLedgerMode.canStart(activity)||!owner.ready())
                throw new IOException("Owner profile unavailable");
            try(var ledger=new CoreFactLedger(activity)){
                var initial=ledger.head(WorkingOwnerState.PROFILE);
                if(initial==null)throw new IOException("Owner profile unavailable");
                var scope=new WorkingJournalReader.ReadScope(WorkingOwnerState.PROFILE,initial.epoch());
                var notes=load(initial.epoch());
                var head=WorkLedgerMode.reader(ledger,()->owner.ready()?WorkingOwnerState.PROFILE:null).changeHead(scope);
                if(head==null||!owner.ready())throw new IOException("Accounting cut unavailable");
                return new AccountingCut(notes,head.revision(),head.correctionSequence());
            }
        }
    }
    private Snapshot save(Activity activity,Snapshot shown,Values values)throws IOException{
        synchronized(LOCK){
            long epoch=activeEpoch(activity);
            if(epoch!=shown.epoch())throw new IOException("Profile changed");
            var current=load(epoch);
            if(!current.equals(shown))throw new IOException("Note changed");
            if(values.equals(current.values()))return current;
            long now=Instant.now().toEpochMilli();
            if(current.revision()==Long.MAX_VALUE||now<1||now<current.savedAt())
                throw new IOException("Version or clock unavailable");
            var next=new Snapshot(epoch,current.revision()+1,now,values);
            var text="v2|"+next.epoch()+"|"+next.revision()+"|"+next.savedAt()
                +"|"+values.target()+"|"+values.carbRatio()+"|"+values.sensitivity()
                +"|"+values.context().illness().name()+"|"+values.context().activity().name();
            FileOutputStream out=null;
            try{
                out=file.startWrite();out.write(text.getBytes(StandardCharsets.US_ASCII));out.getFD().sync();
                file.finishWrite(out);out=null;
            }catch(IOException|RuntimeException failed){
                if(out!=null)file.failWrite(out);
                throw new IOException("Cannot persist new note",failed);
            }
            if(activeEpoch(activity)!=epoch||!Objects.equals(next,load(epoch)))
                throw new IOException("Note not confirmed");
            return next;
        }
    }
    private static EditText field(Activity c,LinearLayout panel,String label,String value){
        var result=new EditText(c);result.setHint(label);result.setContentDescription(label);result.setText(value);
        result.setSingleLine(true);result.setSaveEnabled(false);
        result.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        result.setFilterTouchesWhenObscured(true);panel.addView(result);return result;
    }
    private static void showProtected(AlertDialog.Builder setup){
        var dialog=setup.create();
        var window=dialog.getWindow();
        if(window!=null)window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    private static void editContext(Activity activity,Snapshot snapshot,OwnerContext prior,
                                    java.util.function.Consumer<OwnerContext> apply){
        var selected=new OwnerContext[]{prior};
        var panel=new LinearLayout(activity);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(32,8,32,8);
        var time=new TextView(activity);
        time.setText(snapshot.savedAt()==0?"Отметки ещё не сохранялись."
            :"Последнее сохранение: "+Instant.ofEpochMilli(snapshot.savedAt())+" (UTC)");
        panel.addView(time);
        var illness=new Button(activity);illness.setText(prior.illness().label);
        var level=new Button(activity);level.setText(prior.activity().label);
        illness.setFilterTouchesWhenObscured(true);level.setFilterTouchesWhenObscured(true);
        panel.addView(illness);panel.addView(level);
        var note=new TextView(activity);note.setText("Только отметки. Расчёты и дозы не меняются.");panel.addView(note);
        illness.setOnClickListener(v->{
            var options=Illness.values();
            var labels=java.util.Arrays.stream(options).map(x->x.label).toArray(String[]::new);
            showProtected(new AlertDialog.Builder(activity).setTitle("Отметка о болезни")
                .setSingleChoiceItems(labels,selected[0].illness().ordinal(),(menu,which)->{
                    selected[0]=new OwnerContext(options[which],selected[0].activity());
                    illness.setText(options[which].label);menu.dismiss();
                }).setNegativeButton("Отмена",null));
        });
        level.setOnClickListener(v->{
            var options=ActivityLevel.values();
            var labels=java.util.Arrays.stream(options).map(x->x.label).toArray(String[]::new);
            showProtected(new AlertDialog.Builder(activity).setTitle("Уровень активности")
                .setSingleChoiceItems(labels,selected[0].activity().ordinal(),(menu,which)->{
                    selected[0]=new OwnerContext(selected[0].illness(),options[which]);
                    level.setText(options[which].label);menu.dismiss();
                }).setNegativeButton("Отмена",null));
        });
        showProtected(new AlertDialog.Builder(activity).setTitle("Болезнь и активность").setView(panel)
            .setNegativeButton("Отмена",null).setPositiveButton("Готово",(dialog,which)->apply.accept(selected[0])));
    }
    record HighContext(long revision,String ownerTarget,String illness,String activityLevel) {}
    static HighContext readHighContext(Activity activity)throws IOException {
        var notes=new WorkOwnerParameterNotes(activity);
        synchronized(LOCK){
            long epoch=activeEpoch(activity);
            var snapshot=notes.load(epoch);
            if(activeEpoch(activity)!=epoch)throw new IOException("Profile changed");
            var value=snapshot.values();
            return new HighContext(snapshot.revision(),value.target(),value.context().illness().label,value.context().activity().label);
        }
    }
    static void open(Activity activity){
        if(!activity.hasWindowFocus())return;
        var notes=new WorkOwnerParameterNotes(activity);
        final AccountingCut cut;
        try{cut=notes.readAccountingCut(activity);}
        catch(RuntimeException|IOException unavailable){
            new AlertDialog.Builder(activity).setMessage("Ручная запись недоступна. Существующие данные не изменены.")
                .setPositiveButton("Закрыть",null).show();return;
        }
        var snapshot=cut.notes();
        var panel=new LinearLayout(activity);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(32,8,32,8);
        var status=new TextView(activity);
        status.setText("Ревизия "+snapshot.revision()+". Только запись. Расчёты не используют эти данные.");
        panel.addView(status);
        var accounting=new TextView(activity);accounting.setText(cut.caption());panel.addView(accounting);
        var draftContext=new OwnerContext[]{snapshot.values().context()};
        var context=new Button(activity);context.setText("Болезнь и активность");
        context.setFilterTouchesWhenObscured(true);panel.addView(context);
        context.setOnClickListener(v->editContext(activity,snapshot,draftContext[0],chosen->draftContext[0]=chosen));
        var target=field(activity,panel,"Цель, ммоль/л",snapshot.values().target());
        var ratio=field(activity,panel,"УК, г/ЕД",snapshot.values().carbRatio());
        var sensitivity=field(activity,panel,"ФЧИ, ммоль/л/ЕД",snapshot.values().sensitivity());
        var scroll=new android.widget.ScrollView(activity);scroll.addView(panel);
        var dialog=new AlertDialog.Builder(activity).setTitle("Ручные настройки")
            .setView(scroll).setNegativeButton("Закрыть",null).setPositiveButton("Сохранить",null).create();
        dialog.setOnShowListener(ignored->{
            var save=dialog.getButton(AlertDialog.BUTTON_POSITIVE);save.setFilterTouchesWhenObscured(true);
            save.setOnClickListener(v->{
                if(!dialog.isShowing()||!save.hasWindowFocus())return;
                try{
                    var next=notes.save(activity,snapshot,new Values(decimal(target.getText().toString()),
                        decimal(ratio.getText().toString()),decimal(sensitivity.getText().toString()),draftContext[0]));
                    status.setText("Ревизия "+next.revision()+". Сохранено как запись, без расчётов.");
                    accounting.setText("Срез изменился. Откройте экран снова для проверки версий.");
                    save.setEnabled(false);target.setEnabled(false);ratio.setEnabled(false);sensitivity.setEnabled(false);context.setEnabled(false);
                }catch(IllegalArgumentException invalid){
                    status.setText("Проверьте запись: пусто или положительное десятичное число.");
                }catch(IOException|RuntimeException failure){
                    status.setText("Не удалось подтвердить сохранение. Закройте и откройте экран снова.");
                }
            });
        });
        var window=dialog.getWindow();
        if(window!=null)window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
}
