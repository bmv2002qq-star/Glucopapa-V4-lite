package org.glukopapa.v4.lite.working;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;

/** Included only with the separately marked, emulator-only functional restore proof. */
public final class WorkFunctionalBoundRestoreHost extends WorkingV2FilesActivity {
    private static final String PROTECTED_TEST="org.glukopapa.v4.lite.internalAttemptV2";
    private record Pair(WorkInstalledModule.InstallStamp meal,WorkInstalledModule.InstallStamp injection){}
    private Pair initialPair;
    @Override protected void onCreate(Bundle state){
        if(firstRestoreOnly()&&allowedPackage())initialPair=installedPair();
        super.onCreate(state);
    }
    private Pair installedPair(){
        var meal=protectedStamp(WorkingOwnerState.M02,WorkPairPins.M02);
        var injection=protectedStamp(WorkingOwnerState.M03,WorkPairPins.M03);
        return meal==null||injection==null||meal.uid()==injection.uid()?null:new Pair(meal,injection);
    }
    private WorkInstalledModule.InstallStamp protectedStamp(String packageName,String pin){
        if(!WorkInstalledModule.validSha(pin))return null;
        try{
            var pm=getPackageManager();
            var info=pm.getPackageInfo(packageName,WorkInstalledModule.FLAGS);
            var app=info.applicationInfo;
            if(app==null||!app.enabled||app.uid==Process.myUid()||!packageName.equals(app.packageName))return null;
            int state=pm.getApplicationEnabledSetting(packageName);
            if(state!=PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                &&state!=PackageManager.COMPONENT_ENABLED_STATE_ENABLED)return null;
            var meta=app.metaData;
            if(meta==null||!Boolean.TRUE.equals(meta.get(PROTECTED_TEST))
                ||(info.splitNames!=null&&info.splitNames.length>0)
                ||(app.splitSourceDirs!=null&&app.splitSourceDirs.length>0)
                ||(app.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0)return null;
            var identity=WorkInstalledModule.identity(info);
            if(identity==null||!packageName.equals(identity.pkg())||!pin.equals(identity.signer())
                ||!WorkModuleUpdatePolicy.moduleFor(packageName).equals(identity.module())||identity.version()<2
                ||identity.androidMin()<34||identity.androidMin()>Build.VERSION.SDK_INT
                ||identity.apiMin()==null||identity.apiMin()!=1||identity.apiMax()==null||identity.apiMax()!=1)return null;
            return new WorkInstalledModule.InstallStamp(packageName,identity.version(),pin,app.uid,app.sourceDir,info.lastUpdateTime,true);
        }catch(PackageManager.NameNotFoundException|RuntimeException rejected){return null;}
    }
    private boolean samePair(){
        if(initialPair==null)return false;
        var current=installedPair();
        return current!=null&&current.equals(initialPair);
    }
    @Override protected String firstRestoreBlockedMessage(){
        return samePair()?super.firstRestoreBlockedMessage()
            :"Для восстановления нужны оба совместимых модуля: еда и инъекции. Откройте экран заново после проверки комплекта.";
    }
    @Override protected boolean allowedPackage(){
        return WorkLedgerMode.functional()&&WorkLedgerMode.FILES&&WorkBuildFeatures.BOUND_ATTEMPTS
            &&WorkLedgerMode.canStart(this)&&"org.glukopapa.v4.lite.core".equals(getPackageName());
    }
    @Override protected boolean activeOwner(){
        if(!allowedPackage())return false;
        var owner=new WorkingOwnerState(this);
        return firstRestoreOnly()?owner.firstRestoreAccessUnused()&&samePair():owner.ready();
    }
    @Override protected boolean firstRestoreOnly(){return WorkBuildFeatures.FIRST_RESTORE;}
    @Override protected WorkingOwnerState firstRestoreOwner(){return new WorkingOwnerState(this);}
    @Override protected boolean legacyImportAllowed(){return false;}
}
