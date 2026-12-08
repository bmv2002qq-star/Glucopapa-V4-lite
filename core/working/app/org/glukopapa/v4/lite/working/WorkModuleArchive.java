package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

import static org.glukopapa.v4.lite.working.WorkInstalledModule.*;

/** CORE-private inspection. This deliberately does not install the archive. */
final class WorkModuleArchive {
    private static final long LIMIT=256L*1024*1024;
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

    private static boolean shaEquals(String a,String b) {
        return validSha(a) && validSha(b) && MessageDigest.isEqual(HexFormat.of().parseHex(a),HexFormat.of().parseHex(b));
    }


}
