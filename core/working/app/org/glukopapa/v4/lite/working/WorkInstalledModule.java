package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Read-only verification of installed module identity; no archive, hashing of APK files or install path. */
final class WorkInstalledModule {
    private WorkInstalledModule(){}
    static final PackageManager.PackageInfoFlags FLAGS=PackageManager.PackageInfoFlags.of(
        PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA);
    /** Primitives for private persistence; no Java object deserialization is required. */
    record InstallStamp(String packageName,long version,String signer,int uid,String sourceDir,
                        long lastUpdateTime,boolean enabled) {
        InstallStamp {
            if(WorkModuleUpdatePolicy.moduleFor(packageName).isEmpty() || version<=0 || !validSha(signer)
                || uid<android.os.Process.FIRST_APPLICATION_UID || lastUpdateTime<=0)
                throw new IllegalArgumentException("Invalid installed module identity");
            basePath(sourceDir);
        }
    }
    record InstalledFile(WorkModuleUpdatePolicy.Identity identity,Path path,int uid,
                                 boolean enabled,long lastUpdateTime) {
        InstallStamp stamp() {
            return new InstallStamp(identity.pkg(),identity.version(),identity.signer(),uid,path.toString(),
                lastUpdateTime,enabled);
        }
    }

    /** Cheap live identity estimate: PackageManager only, no stat or APK reads. */
    static InstallStamp currentStamp(Context context,String pkg) {
        String role=WorkModuleUpdatePolicy.moduleFor(pkg);
        String pin=new WorkModuleUpdatePolicy.Pins(WorkPairPins.M01,WorkPairPins.M02,WorkPairPins.M03).forModule(role);
        if(!validSha(pin))return null;
        try {
            var first=context.getPackageManager().getPackageInfo(pkg,FLAGS);
            return installedFile(first,pkg,pin).stamp();
        } catch(IOException | PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    static InstalledFile installedFile(PackageInfo info,String pkg,String pin)throws IOException {
        var identity=identity(info);
        // The current install policy accepts a trusted legacy baseline without WORK metadata.
        // Preserve that behaviour; only confirmed targets must satisfy the modern contract.
        if(identity==null || !pkg.equals(identity.pkg()) || !identity.singleBase()
            || identity.version()<=0 || !pin.equals(identity.signer()) || info.applicationInfo.sourceDir==null)
            throw new IOException("Installed identity not confirmed");
        var app=info.applicationInfo;
        var path=basePath(app.sourceDir);
        return new InstalledFile(identity,path,app.uid,app.enabled,info.lastUpdateTime);
    }

    // Lexical only: this path comes from PackageManager and must already name one normalized base.
    private static Path basePath(String sourceDir) {
        if(sourceDir==null || sourceDir.length()>4096)throw new IllegalArgumentException("Missing base path");
        var path=Path.of(sourceDir);
        if(!path.isAbsolute() || !path.normalize().equals(path) || !path.toString().equals(sourceDir)
            || path.getFileName()==null || !"base.apk".equals(path.getFileName().toString()))
            throw new IllegalArgumentException("Expected single normalized base APK");
        return path;
    }

    static boolean validSha(String hash) { return hash!=null && hash.matches("[0-9a-f]{64}"); }
    static boolean installedMatches(Context context,String pkg,long version) {
        try {
            var info=context.getPackageManager().getPackageInfo(pkg,FLAGS);
            var value=identity(info);
            if(value==null || value.version()!=version || !info.applicationInfo.enabled)return false;
            return compatible(value);
        } catch(PackageManager.NameNotFoundException | RuntimeException e) {return false;}
    }

    static boolean compatible(WorkModuleUpdatePolicy.Identity value) {
        var pins=new WorkModuleUpdatePolicy.Pins(WorkPairPins.M01,WorkPairPins.M02,WorkPairPins.M03);
        return WorkModuleUpdatePolicy.check(value,null,pins,Build.VERSION.SDK_INT)==WorkModuleUpdatePolicy.Decision.ACCEPT;
    }

    private static Integer integer(Bundle bundle,String key) {
        Object value=bundle==null?null:bundle.get(key);
        return value instanceof Integer number?number:null;
    }

    static WorkModuleUpdatePolicy.Identity identity(PackageInfo info) {
        if(info==null || info.applicationInfo==null)return null;
        var app=info.applicationInfo;
        var meta=app.metaData;
        String signer=null;var signing=info.signingInfo;
        if(signing!=null && !signing.hasMultipleSigners()) {
            var current=signing.getApkContentsSigners();
            if(current!=null && current.length==1)signer=HexFormat.of().formatHex(sha256().digest(current[0].toByteArray()));
        }
        boolean trial=meta!=null && (meta.containsKey("org.glukopapa.v4.lite.internalLedgerV2")
            || meta.containsKey("org.glukopapa.v4.lite.internalAttemptV2"));
        boolean single=!trial && (info.splitNames==null || info.splitNames.length==0)
            && (app.splitSourceDirs==null || app.splitSourceDirs.length==0)
            && (app.flags&(ApplicationInfo.FLAG_DEBUGGABLE|ApplicationInfo.FLAG_TEST_ONLY))==0;
        return new WorkModuleUpdatePolicy.Identity(info.packageName,
            meta==null?null:meta.getString(WorkModuleUpdatePolicy.MODULE),info.getLongVersionCode(),app.minSdkVersion,
            integer(meta,WorkModuleUpdatePolicy.API_MIN),integer(meta,WorkModuleUpdatePolicy.API_MAX),signer,single);
    }

    static MessageDigest sha256() {
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
}
