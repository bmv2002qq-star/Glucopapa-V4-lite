package org.glukopapa.v4.lite.g0.core;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.widget.*;
import java.time.Instant;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
final class BackupUiProof{
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static void await(Instrumentation i,Activity a,String text)throws Exception{
        long end=android.os.SystemClock.uptimeMillis()+15000;
        while(android.os.SystemClock.uptimeMillis()<end){
            var ok=new java.util.concurrent.atomic.AtomicBoolean();
            i.runOnMainSync(()->ok.set(((TextView)a.getWindow().getDecorView().findViewWithTag("backup-status")).getText().toString().contains(text)));
            if(ok.get())return;Thread.sleep(100);
        }throw new IllegalStateException("Missing UI marker "+text);
    }
    static void tap(Instrumentation i,Activity a,String tag){
        i.runOnMainSync(()->{var b=(Button)a.getWindow().getDecorView().findViewWithTag(tag);
            check(b!=null&&b.isEnabled()&&b.performClick(),"Unavailable "+tag);
        });i.waitForIdleSync();
    }
    static void dialog(Instrumentation i,BackupFixtureActivity a,int which){
        i.runOnMainSync(()->{var d=a.activeConfirmation();check(d!=null&&d.isShowing(),"Confirmation absent");
            check(d.getButton(which).performClick(),"Dialog button");});i.waitForIdleSync();
    }
    static String run(Instrumentation i,Context c)throws Exception{
        var backup=new FixtureBackup(c);backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);
        var p=TypedFixtureProof.P;var t=TypedFixtureProof.T;
        try(var store=new TypedFixtureStore(c)){
            var svc=new FactService(store);
            check(svc.submit(TypedFixtureProof.caller(Module.M02,p),TypedFixtureProof.meal(p)) instanceof FactService.Committed,"Seed");
        }
        var a=(BackupFixtureActivity)i.startActivitySync(new Intent(c,BackupFixtureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            await(i,a,"Копия не выбрана");
            tap(i,a,"backup-create");await(i,a,"Копия создана");await(i,a,"SHA-256:");
            tap(i,a,"backup-restore");dialog(i,a,android.content.DialogInterface.BUTTON_NEGATIVE);
            try(var store=new TypedFixtureStore(c)){check(TypedFixtureStore.state(store.getReadableDatabase())[0]==1,"Cancel mutation");
                var settings=new SettingsFixtureStore(store);
                settings.commit(p,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),t,t,SettingsFixtureStore.Fault.NONE);}
            // Selection is stale because another transaction changed the live database.
            tap(i,a,"backup-restore");dialog(i,a,android.content.DialogInterface.BUTTON_POSITIVE);
            await(i,a,"Операция не подтверждена");
            try(var store=new TypedFixtureStore(c)){check(TypedFixtureStore.state(store.getReadableDatabase())[0]==2,"Stale UI mutated database");}
            tap(i,a,"backup-inspect");await(i,a,"Копия проверена");
            tap(i,a,"backup-restore");dialog(i,a,android.content.DialogInterface.BUTTON_POSITIVE);
            await(i,a,"Восстановление подтверждено · Ревизия 3 · Эпоха 1");
            try(var store=new TypedFixtureStore(c)){
                check(new CorrectionFixtureStore(store).current(p,1).facts().size()==1,"Restored UI fact");
                check(new SettingsFixtureStore(store).snapshot(p,1).effective()==null,"Restored pre-settings snapshot");
            }
            return "actual backup UI create inspect cancel stale deny confirmed restore";
        }finally{i.runOnMainSync(a::finish);backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);}
    }
}
