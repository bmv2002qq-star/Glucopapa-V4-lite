package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/** CORE-private inspection. This deliberately does not install the archive. */
final class WorkModuleArchive {
    private static final long LIMIT=256L*1024*1024;
    private static final PackageManager.PackageInfoFlags FLAGS=PackageManager.PackageInfoFlags.of(
        PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA);
    private final Context context;
    private final WorkModuleUpdatePolicy.Pins pins;
    record Inspection(WorkModuleUpdatePolicy.Decision decision,String module,long version,String digest) {}

    WorkModuleArchive(Context context) {
        this.context=context.getApplicationContext();
        pins=new WorkModuleUpdatePolicy.Pins(WorkPairPins.M01,WorkPairPins.M02,WorkPairPins.M03);
    }

    static final class Staged implements AutoCloseable {
        private final Path file;
        private final Inspection inspection;
        Staged(Path file,Inspection inspection){this.file=file;this.inspection=inspection;}
        Inspection inspection(){return inspection;}
        long size() throws IOException {return Files.size(file);}
        void transfer(java.io.OutputStream out) throws IOException {
            try(var in=Files.newInputStream(file)) {
                var digest=sha256();
                new java.security.DigestInputStream(in,digest).transferTo(out);
                if(inspection.digest()==null || !inspection.digest().equals(HexFormat.of().formatHex(digest.digest())))
                    throw new IOException("APK bytes changed");
            }
        }
        @Override public void close() throws IOException {Files.deleteIfExists(file);}
    }

    Inspection inspect(InputStream file) throws IOException {
        try(var result=stage(file)){return result.inspection();}
    }

    Staged stage(InputStream file) throws IOException {
        if(file==null)throw new IOException("No selected file");
        var target=Files.createTempFile(context.getCacheDir().toPath(),"module-update-",".apk");
        boolean held=false;
        try {
            MessageDigest digest=sha256();
            long count=0;
            byte[] block=new byte[64*1024];
            try(var out=Files.newOutputStream(target)) {
                int len;
                while((len=file.read(block))>=0) {
                    if(len==0)throw new IOException("Empty archive stream block");
                    count+=len;if(count>LIMIT)throw new IOException("Archive size");
                    digest.update(block,0,len);out.write(block,0,len);
                }
            } finally { Arrays.fill(block,(byte)0); }
            if(count==0)throw new IOException("Archive size");
            var manager=context.getPackageManager();
            var apk=identity(manager.getPackageArchiveInfo(target.toString(),FLAGS));
            var id=apk==null?"":WorkModuleUpdatePolicy.moduleFor(apk.pkg());
            WorkModuleUpdatePolicy.Identity installed=null;
            if(!id.isEmpty()) {
                try {
                    installed=identity(manager.getPackageInfo(apk.pkg(),FLAGS));
                    if(installed==null)throw new IOException("Installed module cannot be verified");
                } catch(PackageManager.NameNotFoundException noInstalled){ /* known visible module, not installed */ }
            }
            var status=WorkModuleUpdatePolicy.check(apk,installed,pins,Build.VERSION.SDK_INT);
            var inspection=new Inspection(status,id,apk==null?0:apk.version(),
                status==WorkModuleUpdatePolicy.Decision.ACCEPT?HexFormat.of().formatHex(digest.digest()):null);
            held=true;return new Staged(target,inspection);
        } finally { if(!held)Files.deleteIfExists(target); }
    }

    static boolean installedMatches(Context context,String pkg,long version) {
        try {
            var info=context.getPackageManager().getPackageInfo(pkg,FLAGS);
            var value=identity(info);
            if(value==null || value.version()!=version || !info.applicationInfo.enabled)return false;
            var pins=new WorkModuleUpdatePolicy.Pins(WorkPairPins.M01,WorkPairPins.M02,WorkPairPins.M03);
            return WorkModuleUpdatePolicy.check(value,null,pins,Build.VERSION.SDK_INT)==WorkModuleUpdatePolicy.Decision.ACCEPT;
        } catch(PackageManager.NameNotFoundException | RuntimeException e) {return false;}
    }

    private static Integer integer(Bundle bundle,String key) {
        Object value=bundle==null?null:bundle.get(key);
        return value instanceof Integer number?number:null;
    }

    private static WorkModuleUpdatePolicy.Identity identity(PackageInfo info) {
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

    private static MessageDigest sha256() {
        try{return MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
}
