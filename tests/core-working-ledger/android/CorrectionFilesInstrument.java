package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public final class CorrectionFilesInstrument extends Instrumentation {
    private static final String TRIAL=WorkingV2DetailActivity.TRIAL;
    private static final String PROFILE=WorkingV2DetailActivity.PROFILE;
    private WorkingV2FilesActivity activity;
    private static final String PHRASE="V2 Android fixture passphrase 2026";
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean got,String msg){if(!got)throw new AssertionError(msg);}
    private static boolean matches(AccessibilityNodeInfo n,boolean picker,String... labels){
        if(n==null || n.getPackageName()==null)return false;
        String pkg=n.getPackageName().toString();
        if(picker?!pkg.contains("documentsui"):!TRIAL.equals(pkg))return false;
        for(String l:labels)if(l.equalsIgnoreCase(String.valueOf(n.getText())) ||
            l.equalsIgnoreCase(String.valueOf(n.getContentDescription())))return true;
        return false;
    }
    private AccessibilityNodeInfo visit(AccessibilityNodeInfo n,boolean picker,String... labels){
        if(n==null)return null;
        if(matches(n,picker,labels))return n;
        for(int i=0;i<n.getChildCount();i++){
            var match=visit(n.getChild(i),picker,labels);
            if(match!=null)return match;
        }
        return null;
    }
    private AccessibilityNodeInfo waitNode(boolean picker,long timeout,String... labels){
        long until=SystemClock.elapsedRealtime()+timeout;
        while(SystemClock.elapsedRealtime()<until){
            var api=getUiAutomation();
            var match=visit(api.getRootInActiveWindow(),picker,labels);
            if(match!=null)return match;
            for(var window:api.getWindows()){
                match=visit(window.getRoot(),picker,labels);
                if(match!=null)return match;
            }
            SystemClock.sleep(150);
        }
        return null;
    }
    private AccessibilityNodeInfo need(boolean picker,String... labels){
        var result=waitNode(picker,18_000,labels);
        check(result!=null,"Missing UI "+String.join("/",labels));return result;
    }
    private void tap(AccessibilityNodeInfo node){
        for(var n=node;n!=null;n=n.getParent()){
            if(n.isClickable() && n.isEnabled()){check(n.performAction(AccessibilityNodeInfo.ACTION_CLICK),"Native click");return;}
        }
        throw new AssertionError("No clickable control");
    }
    private void phrase(String button){
        long until=SystemClock.elapsedRealtime()+10_000;
        var entered=new java.util.concurrent.atomic.AtomicBoolean();
        while(!entered.get() && SystemClock.elapsedRealtime()<until){
            runOnMainSync(()->{
                var field=activity.fixtureActivePhrase;
                if(field!=null && field.isShown()){field.setText(PHRASE);entered.set(true);}
            });
            if(!entered.get())SystemClock.sleep(120);
        }
        check(entered.get(),"Native phrase dialog was not present");
        tap(need(false,button));
    }
    private void downloads(){
        var menu=waitNode(true,4_000,"Show roots","Open navigation drawer","Open navigation menu","Открыть меню навигации");
        if(menu!=null){tap(menu);tap(need(true,"Downloads","Загрузки"));}
    }

    @Override public void onStart(){
        var c=getTargetContext();var result=new Bundle();WorkingV2FilesActivity screen=null;
        try{
            check(TRIAL.equals(c.getPackageName()),"Disposable only");
            Instant t=Instant.parse("2026-01-02T12:00:00Z");
            var line=new FactCodec.MealLine("r","fixture","manual","1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            String first,second;
            try(var v1=new CoreFactLedger(c)){
                check(v1.initializeProfile(PROFILE),"Fresh fixture");
                var writer=new ConfirmedFactWriter(v1);
                var owner=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02);
                var value=new FactCodec.Meal(List.of(line),null);
                first=writer.confirmMeal(owner,"first",t,t,value).factId();
                second=writer.confirmMeal(owner,"second",t,t,value).factId();
            }
            var older=request("corr-a",first,t);var later=request("corr-b",second,t);
            add(c,older);
            screen=(WorkingV2FilesActivity)startActivitySync(new Intent(c,WorkingV2FilesActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            activity=screen;
            var automation=getUiAutomation();
            var info=automation.getServiceInfo();
            info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            automation.setServiceInfo(info);
            tap(need(false,"Сохранить копию V2"));phrase("Подготовить файл");
            downloads();tap(need(true,"Save","Сохранить"));
            need(false,"Копия V2 сохранена и перечитана.");
            add(c,later);
            openCopy();phrase("Проверить файл");
            need(false,"Подтверждение замены V2");tap(need(false,"Отмена"));
            need(false,"Восстановление отменено. Журнал не изменён.");
            try(var v2=new WorkingV2DetailActivity.Journal(c)){
                check(WorkingCorrectionPreview.correctionSequence(v2.getReadableDatabase(),PROFILE)==2,"Cancellation preserved two corrections");
            }
            openCopy();phrase("Проверить файл");need(false,"Подтверждение замены V2");
            phrase("Восстановить V2");need(false,"Журнал V2 восстановлен. Поправок: 1. Оригинал зашифрован.");
            try(var v2=new WorkingV2DetailActivity.Journal(c)){
                var d=v2.getReadableDatabase();
                check(WorkingCorrectionPreview.correctionSequence(d,PROFILE)==1,"Only exact archived correction");
                var path=c.getNoBackupFilesDir().toPath().resolve("pre-restore-correction-v2");
                try(var files=java.nio.file.Files.list(path)){
                    var list=files.toList();check(list.size()==1,"Protected original");
                    var archive=new WorkingCorrectionArchive(c);
                    check(archive.review(d,java.nio.file.Files.readAllBytes(list.get(0)),PROFILE,PHRASE.toCharArray()).corrections()==2,"Protected original retained both");
                }
            }
            result.putString("result","PASS");result.putString("detail","Actual SAF file saved and read, V2 preview cancel unchanged, explicit native confirmation restores earlier correction and protects current journal");
            finish(Activity.RESULT_OK,result);
        }catch(Exception|AssertionError e){result.putString("result","FAIL");result.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,result);}
        finally{if(screen!=null){var v=screen;runOnMainSync(v::finish);}}
    }
    private void openCopy(){
        tap(need(false,"Выбрать копию V2"));
        var f=waitNode(true,5_000,WorkingV2FilesActivity.NAME);
        if(f==null){downloads();f=need(true,WorkingV2FilesActivity.NAME);}
        tap(f);
    }
    private static CorrectionCodec.Request request(String request,String fact,Instant t){
        return new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,request,0),
            fact,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,t,null,null);
    }
    private static void add(android.content.Context c,CorrectionCodec.Request request){
        try(var v2=new WorkingV2DetailActivity.Journal(c)){
            var preview=new WorkingCorrectionPreview(v2::getWritableDatabase,()->PROFILE,()->10);
            var writer=new WorkingCorrectionWriter(v2::getWritableDatabase,preview);
            check(writer.confirmed(preview.prepare(request).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Seed synthetic correction");
        }
    }
}
