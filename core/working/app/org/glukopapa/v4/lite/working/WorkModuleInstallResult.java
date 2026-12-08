package org.glukopapa.v4.lite.working;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.concurrent.Executors;

/** Private package-install receipt. Pending or unverified bytes cannot authorize journal access. */
public final class WorkModuleInstallResult extends BroadcastReceiver {
    static final String CANCEL="Установка отменена или не завершена. Версия не подтверждена.";
    static final String VERIFIED="Модуль установлен и повторно проверен: ";
    private static final String BLOCK="Модуль отключён: проверка после установки не пройдена.";
    private static final String ERROR="Не удалось надёжно сохранить результат проверки модуля.";
    private static final String ACTION="org.glukopapa.v4.lite.WORK_MODULE_INSTALL_RESULT";
    private static final Object LOCK=new Object();
    private static final java.util.concurrent.ExecutorService VERIFY=Executors.newSingleThreadExecutor();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static WeakReference<WorkModuleInspectionActivity> visible=new WeakReference<>(null);
    private static boolean persistenceFault;

    private enum Phase { ARMED, SUCCESS, CANCELLED, UNCERTAIN }
    private record Attempt(int id,String uri,String pkg,long version,long size,String sha,Phase phase,
        WorkModuleArchive.Observation baseline,boolean priorBlocked) {}

    static void foreground(WorkModuleInspectionActivity activity){visible=new WeakReference<>(activity);}
    static void detached(WorkModuleInspectionActivity activity){if(visible.get()==activity)visible.clear();}
    private static SharedPreferences state(Context c){return c.getSharedPreferences("work-install-result",Context.MODE_PRIVATE);}
    private static boolean tracked(SharedPreferences s) {
        return s.getBoolean("verifiedManaged",false) || s.getString("result","").startsWith(VERIFIED);
    }

    private static WorkInstalledModule.InstallStamp stamp(SharedPreferences s) {
        try {
            if(!s.contains("verifiedPath"))return null;
            return new WorkInstalledModule.InstallStamp(WorkingOwnerState.M01,s.getLong("verifiedVersion",0),
                s.getString("verifiedSigner",""),s.getInt("verifiedUid",-1),s.getString("verifiedPath",""),
                s.getLong("verifiedUpdateTime",0),s.getBoolean("verifiedEnabled",false));
        }catch(RuntimeException malformed){return null;}
    }

    static boolean blocked(Context c){
        if(!WorkBuildFeatures.INSTALL_UI)return false;
        try {
            WorkInstalledModule.InstallStamp expected;
            synchronized(LOCK) {
                var s=state(c);
                if(persistenceFault || s.contains("session") || s.getBoolean("blocked",false))return true;
                if(!tracked(s))return false;
                expected=stamp(s);
            }
            // Never hash or stat an APK on Binder: verify the package generation with PackageManager.
            if(expected==null || !expected.equals(WorkInstalledModule.currentStamp(c,WorkingOwnerState.M01)))return true;
            synchronized(LOCK) {
                var s=state(c);
                return persistenceFault || s.contains("session") || s.getBoolean("blocked",false)
                    || !expected.equals(stamp(s));
            }
        } catch(RuntimeException invalid){return true;}
    }
    static boolean active(Context c){synchronized(LOCK){return state(c).contains("session");}}
    static String last(Context c){synchronized(LOCK){return state(c).getString("result",null);}}
    private static boolean digest(String x){return x!=null && x.matches("[0-9a-f]{64}");}
    private static boolean validSize(long size){return size>0 && size<=WorkModuleArchive.POST_INSTALL_MAX_BYTES;}

    static PendingIntent arm(Context c,int id,String pkg,long version,long size,String sha,WorkModuleArchive.Observation old) {
        if(!WorkBuildFeatures.INSTALL_UI || id<0 || !WorkingOwnerState.M01.equals(pkg) || version<=0
            || !validSize(size) || !digest(sha) || old==null || !pkg.equals(old.packageName())
            || (old.status()!=WorkModuleArchive.InstalledStatus.MISSING
                && (old.status()!=WorkModuleArchive.InstalledStatus.EXACT || old.version()<=0
                    || old.version()>=version || !validSize(old.size()) || !digest(old.sha256()))))
            throw new IllegalArgumentException("Incomplete install evidence");
        var uri=Uri.parse("gp4work://installer/"+id+"/"+UUID.randomUUID());
        var reply=PendingIntent.getBroadcast(c,id,new Intent(c,WorkModuleInstallResult.class).setAction(ACTION).setData(uri),
            PendingIntent.FLAG_MUTABLE);
        synchronized(LOCK) {
            var s=state(c);
            if(persistenceFault || s.contains("session")) {
                reply.cancel();
                throw new IllegalStateException("Outstanding or unpersisted install");
            }
            if(!s.edit().putBoolean("verifiedManaged",tracked(s)).remove("result").remove("completedUri")
                .putInt("session",id).putString("uri",uri.toString())
                .putString("pkg",pkg).putLong("version",version).putLong("size",size).putString("sha",sha)
                .putString("phase",Phase.ARMED.name()).putString("oldStatus",old.status().name())
                .putLong("oldVersion",old.version()).putLong("oldSize",old.size()).putString("oldSha",old.sha256())
                .putBoolean("oldEnabled",old.enabled()).putBoolean("oldCompatible",old.targetCompatible()).commit()) {
                persistenceFault=true;
                reply.cancel();
                throw new IllegalStateException("Cannot bind install result");
            }
        }
        return reply;
    }

    private static Attempt read(SharedPreferences s) {
        String pkg=s.getString("pkg",""), uri=s.getString("uri","");
        int id=s.getInt("session",-1);
        long v=s.getLong("version",0), size=s.getLong("size",0);
        String sha=s.getString("sha",null);
        if(id<0 || !uri.startsWith("gp4work://installer/"+id+"/") || !WorkingOwnerState.M01.equals(pkg)
            || v<=0 || !validSize(size) || !digest(sha))throw new IllegalStateException("Unbound session");
        var oldState=WorkModuleArchive.InstalledStatus.valueOf(s.getString("oldStatus",""));
        var old=new WorkModuleArchive.Observation(oldState,pkg,s.getLong("oldVersion",0),s.getLong("oldSize",0),
            s.getString("oldSha",null),s.getBoolean("oldEnabled",false),s.getBoolean("oldCompatible",false));
        if(oldState==WorkModuleArchive.InstalledStatus.UNREADABLE
            || (oldState==WorkModuleArchive.InstalledStatus.EXACT && (old.version()<=0 || old.version()>=v
                || !validSize(old.size()) || !digest(old.sha256()))))throw new IllegalStateException("Unbound baseline");
        return new Attempt(id,uri,pkg,v,size,sha,Phase.valueOf(s.getString("phase","")),old,s.getBoolean("blocked",false));
    }

    private static void notifyResult(Context c,String uri,String result) {
        MAIN.post(()->{
            boolean last;
            synchronized(LOCK) {
                var s=state(c);
                last=!s.contains("session") && uri.equals(s.getString("completedUri",""))
                    && result.equals(s.getString("result",""));
            }
            var activity=visible.get();
            if(last && activity!=null)activity.installStatus(result);
        });
    }

    private static void finishLocked(Context c,String uri,String result,boolean block) {
        finishLocked(c,uri,result,block,null);
    }

    private static void finishLocked(Context c,String uri,String result,boolean block,WorkInstalledModule.InstallStamp verified) {
        var s=state(c);
        var retained=verified==null?stamp(s):verified;
        boolean managed=verified!=null || tracked(s);
        var edit=s.edit().clear().putString("result",result).putString("completedUri",uri)
            .putBoolean("blocked",block).putBoolean("verifiedManaged",managed);
        if(retained!=null) {
            edit.putLong("verifiedVersion",retained.version()).putString("verifiedSigner",retained.signer())
                .putInt("verifiedUid",retained.uid()).putString("verifiedPath",retained.sourceDir())
                .putLong("verifiedUpdateTime",retained.lastUpdateTime()).putBoolean("verifiedEnabled",retained.enabled());
        }
        if(!edit.commit()) {
            persistenceFault=true;
            MAIN.post(()->{var a=visible.get();if(a!=null)a.installStatus(ERROR);});
            return;
        }
        notifyResult(c,uri,result);
    }

    static void abandon(Context c,int id) {
        try{c.getPackageManager().getPackageInstaller().abandonSession(id);}
        catch(RuntimeException ignored){/* already abandoned or finished */}
    }

    private static void queue(Context context,int id,String uri,PendingResult callback) {
        Context c=context.getApplicationContext();
        VERIFY.execute(()->{
            try{reconcile(c,id,uri);}
            finally{if(callback!=null)callback.finish();}
        });
    }

    private static void reconcile(Context c,int id,String uri) {
        Attempt attempt;
        synchronized(LOCK) {
            var s=state(c);
            if(!s.contains("session") || id!=s.getInt("session",-1) || !uri.equals(s.getString("uri","")))return;
            try{attempt=read(s);}
            catch(RuntimeException invalid){finishLocked(c,uri,BLOCK,true);return;}
        }
        if(attempt.phase()!=Phase.SUCCESS && attempt.phase()!=Phase.CANCELLED) {
            try{if(c.getPackageManager().getPackageInstaller().getSessionInfo(id)!=null)return;}
            catch(RuntimeException unavailable){return;}
        }
        WorkModuleArchive.Observation now=WorkModuleArchive.observeInstalled(c,attempt.pkg());
        boolean target=WorkModuleArchive.matchesTarget(now,attempt.pkg(),attempt.version(),attempt.size(),attempt.sha());
        boolean unchanged=attempt.phase()==Phase.CANCELLED && WorkModuleArchive.sameBaseline(attempt.baseline(),now);
        boolean verified=attempt.phase()!=Phase.CANCELLED && target && now.stamp()!=null;
        synchronized(LOCK) {
            var s=state(c);
            if(id!=s.getInt("session",-1) || !uri.equals(s.getString("uri","")))return;
            Attempt current;
            try{current=read(s);}
            catch(RuntimeException invalid){finishLocked(c,uri,BLOCK,true);return;}
            if(!attempt.equals(current))return; // A newer observation owns its own queued check.
            if(verified)finishLocked(c,uri,success(attempt.pkg(),attempt.version()),false,now.stamp());
            else if(unchanged)finishLocked(c,uri,CANCEL,attempt.priorBlocked());
            else finishLocked(c,uri,BLOCK,true);
        }
    }

    /** Recover privately, without prompting or assuming the old version is still installed. */
    static void recover(Context c) {
        if(!WorkBuildFeatures.INSTALL_UI)return;
        synchronized(LOCK) {
            var s=state(c);
            if(s.contains("session"))queue(c,s.getInt("session",-1),s.getString("uri",""),null);
        }
    }

    static void commitUncertain(Context c,int id) {
        synchronized(LOCK) {
            var s=state(c);
            if(id!=s.getInt("session",-1))return;
            updatePhase(s,Phase.UNCERTAIN);
            queue(c,id,s.getString("uri",""),null);
        }
    }

    private static void updatePhase(SharedPreferences s,Phase phase) {
        String current=s.getString("phase","");
        if(Phase.SUCCESS.name().equals(current) || Phase.CANCELLED.name().equals(current))return;
        if(!s.edit().putString("phase",phase.name()).commit())persistenceFault=true;
    }

    private static String success(String pkg,long v) {
        return VERIFIED+WorkModuleUpdatePolicy.moduleFor(pkg).toUpperCase(java.util.Locale.ROOT)+", версия "+v+".";
    }

    @Override public void onReceive(Context c,Intent response) {
        if(!WorkBuildFeatures.INSTALL_UI || !ACTION.equals(response.getAction()))return;
        var s=state(c);
        int id=response.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-1);
        var data=response.getData();
        if(id<0 || data==null)return;
        String uri=data.toString();
        synchronized(LOCK) {
            if(id!=s.getInt("session",-1) || !uri.equals(s.getString("uri","")))return;
            if(!WorkingOwnerState.M01.equals(s.getString("pkg",""))) {
                abandon(c,id);
                finishLocked(c,uri,BLOCK,true);
                return;
            }
            int status=response.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
            if(status==PackageInstaller.STATUS_PENDING_USER_ACTION) {
                if(!Phase.ARMED.name().equals(s.getString("phase","")))return;
                var activity=visible.get();
                var confirmation=response.getParcelableExtra(Intent.EXTRA_INTENT,Intent.class);
                if(activity!=null && confirmation!=null && activity.requestPlatformConsent(confirmation))return;
                abandon(c,id);
                updatePhase(s,Phase.UNCERTAIN);
            } else if(status==PackageInstaller.STATUS_SUCCESS)updatePhase(s,Phase.SUCCESS);
            else if(status==PackageInstaller.STATUS_FAILURE_ABORTED)updatePhase(s,Phase.CANCELLED);
            else updatePhase(s,Phase.UNCERTAIN);
            queue(c,id,uri,goAsync());
        }
    }
}
