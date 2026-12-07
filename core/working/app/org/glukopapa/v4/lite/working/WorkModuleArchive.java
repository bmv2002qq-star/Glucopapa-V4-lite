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
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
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

    // A bounded native observation was verified on API 36 by WORK-133. An oversized
    // staged archive can still be inspected, but cannot be accepted by this installed verifier.
    static final long POST_INSTALL_MAX_BYTES=32L*1024*1024;
    enum InstalledStatus { MISSING, EXACT, UNREADABLE }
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
    record Observation(InstalledStatus status,String packageName,long version,long size,String sha256,
                       boolean enabled,boolean targetCompatible,InstallStamp stamp) {
        // Persisted baseline comparisons use the old tuple and do not manufacture an authority stamp.
        Observation(InstalledStatus status,String pkg,long version,long size,String sha,
                    boolean enabled,boolean compatible) {
            this(status,pkg,version,size,sha,enabled,compatible,null);
        }
        private static Observation unavailable(InstalledStatus status,String pkg) {
            return new Observation(status,pkg,0,0,null,false,false);
        }
    }
    private record InstalledFile(WorkModuleUpdatePolicy.Identity identity,Path path,int uid,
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

    /** For a background worker only. No installer, app data or external process is accessed. */
    static Observation observeInstalled(Context context,String pkg) {
        String role=WorkModuleUpdatePolicy.moduleFor(pkg);
        var pins=new WorkModuleUpdatePolicy.Pins(WorkPairPins.M01,WorkPairPins.M02,WorkPairPins.M03);
        String pin=pins.forModule(role);
        if(!validSha(pin))return Observation.unavailable(InstalledStatus.UNREADABLE,pkg);
        var manager=context.getPackageManager();
        PackageInfo first;
        try { first=manager.getPackageInfo(pkg,FLAGS); }
        catch(PackageManager.NameNotFoundException e) {return Observation.unavailable(InstalledStatus.MISSING,pkg);}
        catch(RuntimeException e) {return Observation.unavailable(InstalledStatus.UNREADABLE,pkg);}
        try {
            var baseline=installedFile(first,pkg,pin);
            var before=Files.readAttributes(baseline.path(),BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!before.isRegularFile() || before.size()<1 || before.size()>POST_INSTALL_MAX_BYTES)
                return Observation.unavailable(InstalledStatus.UNREADABLE,pkg);
            var digest=sha256();long size=0;
            var block=new byte[64*1024];
            try(var in=Files.newInputStream(baseline.path(),LinkOption.NOFOLLOW_LINKS)) {
                int count;
                while((count=in.read(block))!=-1) {
                    size+=count;
                    if(count==0 || size>before.size())return Observation.unavailable(InstalledStatus.UNREADABLE,pkg);
                    digest.update(block,0,count);
                }
            } finally {Arrays.fill(block,(byte)0);}
            var after=Files.readAttributes(baseline.path(),BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(size!=before.size() || !after.isRegularFile() || after.size()!=size
                || !before.lastModifiedTime().equals(after.lastModifiedTime())
                || !java.util.Objects.equals(before.fileKey(),after.fileKey())
                || !baseline.equals(installedFile(manager.getPackageInfo(pkg,FLAGS),pkg,pin)))
                return Observation.unavailable(InstalledStatus.UNREADABLE,pkg);
            boolean compatible=WorkModuleUpdatePolicy.check(baseline.identity(),null,pins,Build.VERSION.SDK_INT)
                ==WorkModuleUpdatePolicy.Decision.ACCEPT;
            return new Observation(InstalledStatus.EXACT,pkg,baseline.identity().version(),size,
                HexFormat.of().formatHex(digest.digest()),baseline.enabled(),compatible,baseline.stamp());
        } catch(IOException | PackageManager.NameNotFoundException | RuntimeException e) {
            // An APK disappearing after the initial lookup is not a verified absence.
            return Observation.unavailable(InstalledStatus.UNREADABLE,pkg);
        }
    }

    private static InstalledFile installedFile(PackageInfo info,String pkg,String pin)throws IOException {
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

    static boolean sameBaseline(Observation old,Observation now) {
        if(old==null || now==null || !java.util.Objects.equals(old.packageName(),now.packageName())
            || WorkModuleUpdatePolicy.moduleFor(old.packageName()).isEmpty())return false;
        if(old.status()==InstalledStatus.MISSING && now.status()==InstalledStatus.MISSING)return true;
        return exact(old) && exact(now) && old.enabled()==now.enabled()
            && old.version()==now.version() && old.size()==now.size() && shaEquals(old.sha256(),now.sha256());
    }

    static boolean matchesTarget(Observation installed,String pkg,long version,long size,String sha256) {
        return exact(installed) && installed.enabled() && installed.targetCompatible()
            && installed.packageName().equals(pkg) && installed.version()==version
            && installed.size()==size && shaEquals(installed.sha256(),sha256);
    }

    private static boolean exact(Observation value) {
        return value!=null && value.status()==InstalledStatus.EXACT
            && !WorkModuleUpdatePolicy.moduleFor(value.packageName()).isEmpty() && value.version()>0
            && value.size()>0 && value.size()<=POST_INSTALL_MAX_BYTES && validSha(value.sha256());
    }

    private static boolean validSha(String hash) { return hash!=null && hash.matches("[0-9a-f]{64}"); }
    private static boolean shaEquals(String a,String b) {
        return validSha(a) && validSha(b) && MessageDigest.isEqual(HexFormat.of().parseHex(a),HexFormat.of().parseHex(b));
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
