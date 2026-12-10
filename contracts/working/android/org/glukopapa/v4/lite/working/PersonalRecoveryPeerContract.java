package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.net.Uri;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Product-mode install and read-only compatibility check. Never supplies a write grant or restore ticket. */
final class PersonalRecoveryPeerContract {
    static final String CORE="org.glukopapa.v4.lite.core";
    static final String M02="org.glukopapa.v4.lite.m02", M03="org.glukopapa.v4.lite.m03";
    static final String CORE_MODE="org.glukopapa.v4.lite.personalRecoveryCoreV1";
    static final String ENTRY_MODE="org.glukopapa.v4.lite.personalRecoveryEntryV1";
    static final String METHOD="recovery.compat.v1";
    private static final Set<String> FIELDS=Set.of("challenge","role","coreVersion","peerVersion","protocol");
    private static final long FLAGS=PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA;
    record Stamp(String pkg,String signer,int uid,long version,long updated,String basePath) {}
    private PersonalRecoveryPeerContract(){}
    static boolean entry(String pkg){return M02.equals(pkg)||M03.equals(pkg);}
    static String authority(String pkg){return pkg+".recovery";}
    static Stamp stamp(PackageManager pm,String pkg,String expectedPin){
        if(android.os.Build.VERSION.SDK_INT!=36)return null;
        boolean core=CORE.equals(pkg);
        if(!core && !entry(pkg))return null;
        if(expectedPin!=null && !expectedPin.matches("[0-9a-f]{64}"))return null;
        try{
            var r=pm.getPackageInfo(pkg,PackageManager.PackageInfoFlags.of(FLAGS));
            var a=r.applicationInfo;
            if(a==null || !a.enabled || !pkg.equals(r.packageName) || !pkg.equals(a.packageName)
                || a.uid<android.os.Process.FIRST_APPLICATION_UID || a.sourceDir==null
                || a.minSdkVersion<34 || a.minSdkVersion>android.os.Build.VERSION.SDK_INT
                || (a.flags&(ApplicationInfo.FLAG_TEST_ONLY|ApplicationInfo.FLAG_DEBUGGABLE))!=0
                || r.getLongVersionCode()<2 || r.lastUpdateTime<=0 || r.signingInfo==null)return null;
            if((r.splitNames!=null && r.splitNames.length!=0) || (a.splitSourceDirs!=null && a.splitSourceDirs.length!=0))return null;
            var m=a.metaData;
            if(m==null || !m.getBoolean(core?CORE_MODE:ENTRY_MODE)
                || m.getBoolean("org.glukopapa.v4.lite.internalAttemptV2")
                || m.getBoolean("org.glukopapa.v4.lite.protectedFirstRestoreTest"))return null;
            if(!core && (!pkg.substring(pkg.lastIndexOf('.')+1).equals(m.getString("org.glukopapa.v4.lite.work.module"))
                || m.getInt("org.glukopapa.v4.lite.work.apiMin",-1)!=1
                || m.getInt("org.glukopapa.v4.lite.work.apiMax",-1)!=1))return null;
            int state=pm.getApplicationEnabledSetting(pkg);
            if(state!=PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                && state!=PackageManager.COMPONENT_ENABLED_STATE_ENABLED)return null;
            var signers=r.signingInfo.getApkContentsSigners();
            if(signers==null || signers.length!=1)return null;
            var signer=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray()));
            if(expectedPin!=null && !expectedPin.equals(signer))return null;
            var names=pm.getPackagesForUid(a.uid);
            return names!=null && names.length==1 && pkg.equals(names[0])
                ?new Stamp(pkg,signer,a.uid,r.getLongVersionCode(),r.lastUpdateTime,a.sourceDir):null;
        }catch(PackageManager.NameNotFoundException|java.security.NoSuchAlgorithmException|RuntimeException denied){return null;}
    }
    static boolean current(Context c,Stamp stamp){
        return stamp!=null && stamp.equals(stamp(c.getPackageManager(),stamp.pkg(),stamp.signer()));
    }
    static BooleanSupplier recordingReady(Context c,String corePin){
        var pm=c.getPackageManager();
        var self=stamp(pm,c.getPackageName(),null);
        var core=stamp(pm,CORE,corePin);
        return ()->self!=null && core!=null && entry(self.pkg()) && self.uid()==android.os.Process.myUid()
            && core.uid()!=self.uid() && current(c,self) && current(c,core);
    }
    static Bundle request(Stamp core,Stamp entry,String challenge){
        var b=new Bundle();
        b.putString("challenge",challenge);b.putString("role",entry.pkg());
        b.putLong("coreVersion",core.version());b.putLong("peerVersion",entry.version());b.putInt("protocol",1);
        return b;
    }
    static boolean matches(Bundle b,Stamp core,Stamp entry,String challenge){
        return b!=null && b.keySet().equals(FIELDS) && challenge!=null && challenge.matches("[a-f0-9]{32}")
            && Objects.equals(challenge,b.getString("challenge")) && entry.pkg().equals(b.getString("role"))
            && core.version()==b.getLong("coreVersion",-1) && entry.version()==b.getLong("peerVersion",-1)
            && b.getInt("protocol",0)==1;
    }
    static boolean probe(Context c,Stamp core,Stamp entry){
        if(c==null || core==null || entry==null || !CORE.equals(c.getPackageName()) || !CORE.equals(core.pkg()) || !entry(entry.pkg())
            || core.uid()!=android.os.Process.myUid() || core.uid()==entry.uid()
            || android.os.Looper.myLooper()==android.os.Looper.getMainLooper())return false;
        try{
            var uri=new Uri.Builder().scheme("content").authority(authority(entry.pkg())).build();
            var expected=c.getPackageManager().resolveContentProvider(uri.getAuthority(),0);
            if(expected==null || !entry.pkg().equals(expected.packageName) || !uri.getAuthority().equals(expected.authority)
                || !"org.glukopapa.v4.lite.working.PersonalRecoveryEntryProvider".equals(expected.name)
                || !expected.exported || !expected.enabled || expected.grantUriPermissions || expected.applicationInfo==null
                || expected.applicationInfo.uid!=entry.uid() || !current(c,core) || !current(c,entry))return false;
            String token=java.util.UUID.randomUUID().toString().replace("-","");
            try(var ipc=c.getContentResolver().acquireUnstableContentProviderClient(uri)){
                if(ipc==null || !current(c,core) || !current(c,entry))return false;
                var answer=ipc.call(METHOD,null,request(core,entry,token));
                return matches(answer,core,entry,token) && current(c,core) && current(c,entry);
            }
        }catch(android.os.RemoteException|RuntimeException denied){return false;}
    }
}
