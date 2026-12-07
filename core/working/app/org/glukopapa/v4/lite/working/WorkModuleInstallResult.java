package org.glukopapa.v4.lite.working;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.net.Uri;

import java.util.UUID;

/** Receives system PackageInstaller status only for the private, explicitly committed session. */
public final class WorkModuleInstallResult extends BroadcastReceiver {
    static final String CANCEL="Установка отменена или не завершена. Версия не подтверждена.";
    static final String VERIFIED="Модуль установлен и повторно проверен: ";
    private static final String ACTION="org.glukopapa.v4.lite.WORK_MODULE_INSTALL_RESULT";
    private static java.lang.ref.WeakReference<WorkModuleInspectionActivity> visible=new java.lang.ref.WeakReference<>(null);

    static void foreground(WorkModuleInspectionActivity activity){visible=new java.lang.ref.WeakReference<>(activity);}
    static void detached(WorkModuleInspectionActivity activity){if(visible.get()==activity)visible.clear();}
    private static SharedPreferences state(Context c){return c.getSharedPreferences("work-install-result",Context.MODE_PRIVATE);}
    static boolean blocked(Context c){return WorkBuildFeatures.INSTALL_UI && state(c).getBoolean("blocked",false);}
    static boolean active(Context c){return state(c).contains("session");}
    static String last(Context c){return state(c).getString("result",null);}

    static PendingIntent arm(Context c,int id,String pkg,long version) {
        if(active(c))throw new IllegalStateException("Outstanding install");
        var uri=Uri.parse("gp4work://installer/"+id+"/"+UUID.randomUUID());
        if(!state(c).edit().remove("result").putInt("session",id).putString("uri",uri.toString())
            .putString("pkg",pkg).putLong("version",version).commit())throw new IllegalStateException("Cannot bind install result");
        return PendingIntent.getBroadcast(c,id,new Intent(c,WorkModuleInstallResult.class).setAction(ACTION).setData(uri),
            PendingIntent.FLAG_MUTABLE);
    }

    static void finish(Context c,String result) { finish(c,result,blocked(c)); }
    private static void finish(Context c,String result,boolean block) {
        state(c).edit().clear().putString("result",result).putBoolean("blocked",block).commit();
        var activity=visible.get();
        if(activity!=null)activity.installStatus(result);
    }

    static void abandon(Context c,int id) {
        try{c.getPackageManager().getPackageInstaller().abandonSession(id);}
        catch(RuntimeException ignored){/* already abandoned or finished */}
    }

    /** Recover an inactive session without starting any external UI. */
    static void recover(Context c) {
        var s=state(c);int id=s.getInt("session",-1);
        if(id<0)return;
        try {
            if(c.getPackageManager().getPackageInstaller().getSessionInfo(id)!=null)return;
            String pkg=s.getString("pkg","");
            long v=s.getLong("version",0);
            if(WorkModuleArchive.installedMatches(c,pkg,v))finish(c,success(pkg,v),false);
            else finish(c,CANCEL);
        } catch(RuntimeException e){finish(c,CANCEL);}
    }

    private static String success(String pkg,long v) {
        return VERIFIED+WorkModuleUpdatePolicy.moduleFor(pkg).toUpperCase(java.util.Locale.ROOT)+", версия "+v+".";
    }

    @Override public void onReceive(Context c,Intent response) {
        if(!WorkBuildFeatures.INSTALL_UI || !ACTION.equals(response.getAction()))return;
        var s=state(c);
        int id=s.getInt("session",-1);
        if(id<0 || id!=response.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1)
           || response.getData()==null || !response.getData().toString().equals(s.getString("uri","")))return;
        String pkg=s.getString("pkg","");
        long v=s.getLong("version",0);
        if(!WorkingOwnerState.M01.equals(pkg) || v<=0){abandon(c,id);finish(c,CANCEL);return;}
        int status=response.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
        if(status==PackageInstaller.STATUS_PENDING_USER_ACTION) {
            var activity=visible.get();
            var confirmation=response.getParcelableExtra(Intent.EXTRA_INTENT,Intent.class);
            if(activity!=null && confirmation!=null && activity.requestPlatformConsent(confirmation))return;
            abandon(c,id);finish(c,CANCEL);return;
        }
        if(status==PackageInstaller.STATUS_SUCCESS) {
            if(WorkModuleArchive.installedMatches(c,pkg,v))finish(c,success(pkg,v),false);
            else finish(c,"Модуль отключён: проверка после установки не пройдена.",true);
        } else finish(c,CANCEL);
    }
}
