package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.glukopapa.v4.lite.working.WorkInstalledModule.FLAGS;
import static org.glukopapa.v4.lite.working.WorkInstalledModule.identity;

/** Read-only archive identity review. No installer session, staging handle or update result. */
final class WorkArchiveFileReview {
    static final long LIMIT=256L*1024*1024;
    record Result(WorkModuleUpdatePolicy.Decision decision,String module,long version) {}

    private WorkArchiveFileReview() {}

    static Result inspect(Context context,InputStream file) throws IOException {
        if(file==null)throw new IOException("No selected file");
        var target=Files.createTempFile(context.getCacheDir().toPath(),"module-review-",".apk");
        byte[] block=new byte[64*1024];
        try {
            long count=0;
            try(var out=Files.newOutputStream(target)) {
                int len;
                while((len=file.read(block))>=0) {
                    if(len==0||len>LIMIT-count)throw new IOException("Archive size or empty stream block");
                    count+=len;
                    out.write(block,0,len);
                }
            }
            if(count==0)throw new IOException("Archive size");
            var pins=new WorkModuleUpdatePolicy.Pins(WorkPairPins.M01,WorkPairPins.M02,WorkPairPins.M03);
            return evaluate(context,target,pins);
        } finally {
            Arrays.fill(block,(byte)0);
            Files.deleteIfExists(target);
        }
    }

    static Result evaluate(Context context,Path target,WorkModuleUpdatePolicy.Pins pins) throws IOException {
        var manager=context.getPackageManager();
        var apk=identity(manager.getPackageArchiveInfo(target.toString(),FLAGS));
        var id=apk==null?"":WorkModuleUpdatePolicy.moduleFor(apk.pkg());
        WorkModuleUpdatePolicy.Identity installed=null;
        if(!id.isEmpty()) {
            try {
                installed=identity(manager.getPackageInfo(apk.pkg(),FLAGS));
                if(installed==null)throw new IOException("Installed module cannot be verified");
            } catch(PackageManager.NameNotFoundException noInstalled){ /* visible module, not installed */ }
        }
        var decision=WorkModuleUpdatePolicy.check(apk,installed,pins,Build.VERSION.SDK_INT);
        return new Result(decision,id,apk==null?0:apk.version());
    }
}
