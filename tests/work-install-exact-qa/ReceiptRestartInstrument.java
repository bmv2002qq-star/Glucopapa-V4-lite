package org.glukopapa.v4.lite.qa.installreceipt;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import java.lang.reflect.InvocationTargetException;

/** QA only: invoke actual target CORE classes, never manufacture an Android result Intent. */
public final class ReceiptRestartInstrument extends Instrumentation {
    private static final String CORE="org.glukopapa.v4.lite.core";
    private static final String M01="org.glukopapa.v4.lite.m01";
    private static final String WORK= "org.glukopapa.v4.lite.working.";
    private Bundle args;

    @Override public void onCreate(Bundle input){super.onCreate(input);args=input;start();}
    private static void require(boolean yes,String detail){if(!yes)throw new AssertionError(detail);}

    private static Object call(Class<?> cls,String name,Class<?>[] types,Object... values)throws Exception {
        var method=cls.getDeclaredMethod(name,types);
        method.setAccessible(true);
        try{return method.invoke(null,values);}
        catch(InvocationTargetException e){throw new IllegalStateException(name,e.getCause());}
    }

    private static Object property(Object record,String name)throws Exception {
        var method=record.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(record);
    }

    @Override public void onStart(){
        var evidence=new Bundle();
        try{
            Context core=getTargetContext();
            require(CORE.equals(core.getPackageName()) && Process.myUid()==core.getApplicationInfo().uid
                && Process.myUid()>=Process.FIRST_APPLICATION_UID,"not a real CORE process");
            var loader=core.getClassLoader();
            Class<?> receipt=Class.forName(WORK+"WorkModuleInstallResult",true,loader);
            Class<?> archive=Class.forName(WORK+"WorkModuleArchive",true,loader);
            Class<?> observation=Class.forName(WORK+"WorkModuleArchive$Observation",true,loader);
            require(receipt.getClassLoader()==loader && archive.getClassLoader()==loader,"not the actual installed CORE classes");
            int pid=Process.myPid();
            String stage=args.getString("stage");
            if("arm".equals(stage)) arm(core,receipt,archive,observation,evidence);
            else if("recover".equals(stage)) recover(core,receipt,pid,evidence);
            else throw new AssertionError("unknown phase");
            evidence.putString("pid",Integer.toString(pid));
            evidence.putString("result","PASS");
            finish(Activity.RESULT_OK,evidence);
        }catch(Exception|AssertionError e){
            evidence.putString("result","FAIL");
            evidence.putString("detail",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,evidence);
        }
    }

    private void arm(Context core,Class<?> receipt,Class<?> archive,Class<?> observation,Bundle evidence)throws Exception {
        require(!flag(core,receipt,"active") && !flag(core,receipt,"blocked"),"initial CORE state is not clean");
        var old=call(archive,"observeInstalled",new Class<?>[]{Context.class,String.class},core,M01);
        require("MISSING".equals(String.valueOf(property(old,"status"))),"M01 must actually be absent before arm");
        require(core.getPackageManager().canRequestPackageInstalls(),"trial source permission absent");
        long size=Long.parseLong(args.getString("size","0"));
        String sha=args.getString("sha");
        require(size>0 && sha!=null && sha.matches("[0-9a-f]{64}"),"expected APK controls");
        var installer=core.getPackageManager().getPackageInstaller();
        var params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(M01);
        params.setSize(size);
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id=installer.createSession(params);
        PendingIntent callback=null;
        try {
            callback=(PendingIntent)call(receipt,"arm",
                new Class<?>[]{Context.class,int.class,String.class,long.class,long.class,String.class,observation},
                core,id,M01,1L,size,sha,old);
            require(callback!=null && flag(core,receipt,"active") && flag(core,receipt,"blocked"),"receipt not persisted and blocked");
        } finally {
            // Model a lost-session restart without committing, imitating, or broadcasting an OS result.
            installer.abandonSession(id);
            if(callback!=null)callback.cancel();
        }
        long end=SystemClock.elapsedRealtime()+3000;
        while(installer.getSessionInfo(id)!=null && SystemClock.elapsedRealtime()<end)SystemClock.sleep(30);
        require(installer.getSessionInfo(id)==null && flag(core,receipt,"active") && flag(core,receipt,"blocked"),
            "lost session must leave persisted unresolved receipt");
        evidence.putString("detail","armed real session id, disappeared without callback, persisted active block");
    }

    private void recover(Context core,Class<?> receipt,int pid,Bundle evidence)throws Exception {
        int previous=Integer.parseInt(args.getString("previousPid","0"));
        require(previous>0 && pid!=previous,"CORE did not start a new process");
        var info=core.getPackageManager().getPackageInfo(M01,PackageManager.PackageInfoFlags.of(0));
        require(M01.equals(info.packageName) && info.getLongVersionCode()==1,"actual expected M01 identity absent");
        require(flag(core,receipt,"active") && flag(core,receipt,"blocked"),"not blocked before recovery after process restart");
        call(receipt,"recover",new Class<?>[]{Context.class},core);
        long end=SystemClock.elapsedRealtime()+12000;
        while(flag(core,receipt,"active") && SystemClock.elapsedRealtime()<end)SystemClock.sleep(40);
        require(!flag(core,receipt,"active"),"recovery did not settle");
        String result=(String)call(receipt,"last",new Class<?>[]{Context.class},core);
        boolean blocked=flag(core,receipt,"blocked");
        String mode=args.getString("mode");
        if("exact".equals(mode)) {
            require(!blocked && "Модуль установлен и повторно проверен: M01, версия 1.".equals(result),
                "exact APK did not unblock after recovery");
        } else if("wrong".equals(mode)) {
            require(blocked && "Модуль отключён: проверка после установки не пройдена.".equals(result),
                "same-metadata wrong expected SHA did not remain blocked");
        } else throw new AssertionError("unknown expected outcome");
        evidence.putString("detail",mode+" settled in new CORE process after persisted active block");
    }

    private static boolean flag(Context c,Class<?> receipt,String field)throws Exception {
        return (Boolean)call(receipt,field,new Class<?>[]{Context.class},c);
    }
}
