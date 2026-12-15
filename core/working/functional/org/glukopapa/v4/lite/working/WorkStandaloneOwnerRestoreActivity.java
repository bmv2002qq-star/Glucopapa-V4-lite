package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Compiled only for an explicitly pinned, keyless-built, separately signed standalone CORE. */
public final class WorkStandaloneOwnerRestoreActivity extends WorkingV2FilesActivity {
    private static final String CORE="org.glukopapa.v4.lite.core";
    private static final String MARKER="org.glukopapa.v4.lite.standaloneOwnerRestore";
    private record Install(String source,int uid,long version,long first,long last,String signer) {}
    private volatile Install initial;

    private static Install current(Context context){
        if(context==null || Build.VERSION.SDK_INT!=36 || !CORE.equals(context.getPackageName())
            || !WorkLedgerMode.canStart(context))return null;
        try{
            var info=context.getPackageManager().getPackageInfo(CORE,WorkInstalledModule.FLAGS);
            var app=info.applicationInfo;
            var signing=info.signingInfo;
            if(!CORE.equals(info.packageName) || app==null || !CORE.equals(app.packageName) || !app.enabled
                || app.uid!=android.os.Process.myUid() || app.sourceDir==null
                || (app.flags&(ApplicationInfo.FLAG_DEBUGGABLE|ApplicationInfo.FLAG_TEST_ONLY))!=0
                || (info.splitNames!=null && info.splitNames.length!=0)
                || (app.splitSourceDirs!=null && app.splitSourceDirs.length!=0)
                || info.getLongVersionCode()!=WorkStandaloneOwnerRestorePin.VERSION
                || info.firstInstallTime<=0 || info.lastUpdateTime<info.firstInstallTime
                || app.metaData==null || !app.metaData.getBoolean(MARKER,false)
                || !("sha256:"+WorkStandaloneOwnerRestorePin.CERT_SHA256)
                    .equals(app.metaData.getString("org.glukopapa.v4.lite.standaloneOwnerRestoreCert"))
                || signing==null || signing.hasMultipleSigners())return null;
            var signers=signing.getApkContentsSigners();
            if(signers==null || signers.length!=1 || signers[0]==null)return null;
            var cert=WorkInstalledModule.sha256().digest(signers[0].toByteArray());
            var pin=HexFormat.of().parseHex(WorkStandaloneOwnerRestorePin.CERT_SHA256);
            if(!MessageDigest.isEqual(cert,pin))return null;
            return new Install(app.sourceDir,app.uid,info.getLongVersionCode(),info.firstInstallTime,
                info.lastUpdateTime,HexFormat.of().formatHex(cert));
        }catch(PackageManager.NameNotFoundException|RuntimeException refused){return null;}
    }

    static boolean mayOpen(Context context){
        return current(context)!=null && new WorkingOwnerState(context).firstRestoreAccessUnused();
    }

    @Override protected void onCreate(android.os.Bundle state){
        initial=current(this);
        super.onCreate(state);
    }
    @Override protected boolean allowedPackage(){
        var intent=getIntent();
        return CORE.equals(getPackageName()) && intent!=null && intent.getData()==null
            && intent.getAction()==null && intent.getExtras()==null && intent.getClipData()==null;
    }
    @Override protected boolean recoveryRuntimeAllowed(){
        var exact=initial;
        return exact!=null && exact.equals(current(this));
    }
    @Override protected boolean firstRestoreOnly(){return true;}
    @Override protected boolean legacyImportAllowed(){return false;}
    @Override protected WorkingOwnerState firstRestoreOwner(){return new WorkingOwnerState(this);}
    @Override protected boolean activeOwner(){
        return allowedPackage() && recoveryRuntimeAllowed() && firstRestoreOwner().firstRestoreAccessUnused();
    }
}
