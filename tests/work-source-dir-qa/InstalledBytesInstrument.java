package org.glukopapa.v4.lite.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.pm.PackageManager;
import android.os.Bundle;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

public final class InstalledBytesInstrument extends Instrumentation {
    private static final String CORE="org.glukopapa.v4.lite.core", M01="org.glukopapa.v4.lite.m01";
    private Bundle args;
    @Override public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
    private static boolean matches(String expected,String actual){
        return expected!=null && expected.matches("[0-9a-f]{64}") && expected.equals(actual);
    }
    private record App(Path path,int uid,long version,String signer){}
    private static App inspect(PackageManager pm) throws Exception {
        var p=pm.getPackageInfo(M01,PackageManager.GET_SIGNING_CERTIFICATES);
        var a=p.applicationInfo;
        require(M01.equals(p.packageName) && a!=null && a.enabled && a.sourceDir!=null
            && (a.splitSourceDirs==null || a.splitSourceDirs.length==0),"single installed base");
        require(p.signingInfo!=null && !p.signingInfo.hasMultipleSigners(),"single signer");
        var s=p.signingInfo.getApkContentsSigners();
        require(s!=null && s.length==1,"one current signer");
        var path=Path.of(a.sourceDir);
        require(path.isAbsolute() && "base.apk".equals(path.getFileName().toString()),"installed source path");
        var cert=MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray());
        return new App(path,a.uid,p.getLongVersionCode(),HexFormat.of().formatHex(cert));
    }
    private static String hash(Path path,long size) throws Exception {
        var before=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        require(before.isRegularFile() && before.size()==size && size>0 && size<=32L*1024*1024,"size and type");
        var digest=MessageDigest.getInstance("SHA-256");
        long total=0;
        try(var file=FileChannel.open(path,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)) {
            require(file.size()==size,"opened file size");
            var b=ByteBuffer.allocate(32768);
            for(int n;(n=file.read(b))!=-1;){
                require(n>0 && (total+=n)<=size,"bounded read");
                b.flip();digest.update(b);b.clear();
            }
            require(total==size && file.size()==size,"complete read");
        }
        var after=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        require(after.isRegularFile() && after.size()==size && Objects.equals(before.fileKey(),after.fileKey())
            && before.lastModifiedTime().equals(after.lastModifiedTime()),"file did not change");
        return HexFormat.of().formatHex(digest.digest());
    }
    @Override public void onStart(){
        var result=new Bundle();
        try {
            var context=getTargetContext();
            int uid=android.os.Process.myUid();
            require(CORE.equals(context.getPackageName()) && uid==context.getApplicationInfo().uid
                && uid>=10000,"actual installed CORE application UID");
            var pm=context.getPackageManager();
            var app=inspect(pm);
            require(app.uid()!=uid && app.version()==1 && matches(args.getString("m01Cert"),app.signer()),"expected M01 identity");
            String actual=hash(app.path(),Long.parseLong(args.getString("m01Bytes")));
            require(app.equals(inspect(pm)) && matches(args.getString("m01Sha"),actual),"exact selected bytes");
            String wrong=(actual.charAt(0)=='0'?'1':'0')+actual.substring(1);
            require(!matches(wrong,actual) && !matches(null,actual),"wrong or missing SHA refused");
            result.putString("result","PASS");
            result.putString("detail","Actual CORE application UID read installed M01 base APK; exact SHA matched; wrong and missing expectations refused");
            finish(Activity.RESULT_OK,result);
        } catch(Exception|AssertionError failure){
            result.putString("result","FAIL");
            result.putString("detail",android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
