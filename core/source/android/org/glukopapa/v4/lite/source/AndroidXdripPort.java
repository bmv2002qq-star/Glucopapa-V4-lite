package org.glukopapa.v4.lite.source;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.Signature;
import android.database.Cursor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Looper;
import java.math.BigDecimal;
import java.io.IOException;
import java.io.FileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.glukopapa.v4.lite.source.XdripDisplayContract.*;

/** Staged Android binding: fixed read-only query, explicit caller-supplied approved pin.
 * No automatic pin approval, source scheduling, writes, or persistence.
 */
public final class AndroidXdripPort implements ProviderReadGate.Port {
    private final Context context;
    private final CancellationSignal cancellation;
    private static final long MAX_BYTES=64L*1024*1024;
    private final Pin approvedPin;
    private final String apkSha256;
    private Installation checkedInstallation;
    private boolean exactBytes;

    public AndroidXdripPort(Context context,CancellationSignal cancellation){
        this(context,cancellation,null,"");
    }
    AndroidXdripPort(Context context,CancellationSignal cancellation,Pin approvedPin,String apkSha256){
        this.context=java.util.Objects.requireNonNull(context).getApplicationContext();
        this.cancellation=java.util.Objects.requireNonNull(cancellation);
        this.approvedPin=approvedPin;this.apkSha256=java.util.Objects.requireNonNull(apkSha256);
        if(!apkSha256.isEmpty()&&(approvedPin==null||!apkSha256.matches("[a-f0-9]{64}")))
            throw new IllegalArgumentException("Strict source requires approved package and digest");
    }
    private void trace(String step){
        if(!apkSha256.isEmpty()&&"ranchu".equals(android.os.Build.HARDWARE)&&android.os.Build.VERSION.SDK_INT==36)
            android.util.Log.w("GP4SourceProof",step);
    }
    @Override public Observed observe(){
        cancellation.throwIfCanceled();
        PackageManager pm=context.getPackageManager();
        try{
            ProviderInfo p=pm.resolveContentProvider(XdripDisplayContract.AUTHORITY,0);
            if(p==null||!XdripDisplayContract.DEFAULT_PACKAGE.equals(p.packageName)||p.applicationInfo==null)
                return null;
            PackageInfo pkg=pm.getPackageInfo(p.packageName,PackageManager.GET_SIGNING_CERTIFICATES);
            Signature[] signers=pkg.signingInfo==null?null:pkg.signingInfo.getApkContentsSigners();
            boolean single=signers!=null&&signers.length==1;
            String cert=single?HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray())):"";
            int uid=p.applicationInfo.uid;
            String[] uidPackages=pm.getPackagesForUid(uid);
            var app=pkg.applicationInfo;
            var providerApp=p.applicationInfo;
            boolean baseOnly=app!=null && app.sourceDir!=null && !app.sourceDir.isBlank()
                && app.sourceDir.equals(providerApp.sourceDir)
                && noSplits(app.splitSourceDirs) && noSplits(providerApp.splitSourceDirs) && pkg.lastUpdateTime>0;
            boolean exact=uidPackages!=null&&uidPackages.length==1&&p.packageName.equals(uidPackages[0])
                &&pkg.applicationInfo!=null&&pkg.applicationInfo.uid==uid;
            var observed=new Observed(p.packageName,p.authority,cert,pkg.getLongVersionCode(),pkg.versionName,uid,p.exported,
                exact&&baseOnly&&p.enabled&&providerApp.enabled,single,
                baseOnly?new Installation(app.sourceDir,pkg.lastUpdateTime):null);
            if(apkSha256.isEmpty())return observed;
            if(!XdripDisplayContract.match(approvedPin,observed).matched()){trace("metadata_rejected");return observed;}
            trace("metadata_matched");
            if(exactApk(observed.installation())){trace("digest_matched");return observed;}
            trace("digest_rejected");
            return new Observed(observed.packageName(),observed.authority(),observed.signerSha256(),
                observed.versionCode(),observed.versionName(),observed.uid(),observed.exported(),false,
                observed.singleSigner(),observed.installation());
        }catch(PackageManager.NameNotFoundException e){return null;}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException("Digest unavailable",e);}
        catch(RuntimeException e){trace("observe_exception_"+e.getClass().getSimpleName());throw e;}
    }
    private boolean exactApk(Installation installation)throws java.security.NoSuchAlgorithmException {
        if(Looper.myLooper()==Looper.getMainLooper()||installation==null)return false;
        // One port is used for a single check/preview. A new installation is never a cache hit.
        if(checkedInstallation!=null && installation.equals(checkedInstallation))return exactBytes;
        checkedInstallation=installation;exactBytes=false;
        var path=installation.basePath();
        if(path==null || !path.matches("/data/app/(?:[A-Za-z0-9_.~+=-]+/){1,4}base[.]apk"))return false;
        for(var segment:path.split("/"))if(".".equals(segment)||"..".equals(segment))return false;
        trace("base_path_validated");
        FileDescriptor fd=null;
        try{
            fd=Os.open(path,OsConstants.O_RDONLY|OsConstants.O_CLOEXEC|OsConstants.O_NOFOLLOW,0);
            trace("opened_base");
            var before=Os.fstat(fd);
            if(!OsConstants.S_ISREG(before.st_mode)||before.st_size<=0||before.st_size>MAX_BYTES)return false;
            long count=0;var sha=MessageDigest.getInstance("SHA-256");
            var chunk=new byte[64*1024];
            while(true){
                cancellation.throwIfCanceled();
                int n=Os.read(fd,chunk,0,chunk.length);
                if(n==0)break;
                count+=n;
                if(count>before.st_size)return false;
                sha.update(chunk,0,n);
            }
            var after=Os.lstat(path);
            exactBytes=count==before.st_size&&after.st_size==before.st_size&&after.st_ino==before.st_ino
                &&after.st_dev==before.st_dev&&after.st_mtime==before.st_mtime&&after.st_ctime==before.st_ctime
                &&apkSha256.equals(HexFormat.of().formatHex(sha.digest()));
        }catch(IOException|ErrnoException|SecurityException unreadable){trace("base_exception_"+unreadable.getClass().getSimpleName());return false;}
        finally{if(fd!=null)try{Os.close(fd);}catch(ErrnoException ignored){}}
        return exactBytes;
    }
    private static boolean noSplits(String[] paths){return paths==null||paths.length==0;}
    private static int required(Cursor c,String name){return c.getColumnIndexOrThrow(name);}
    private static Boolean flag(Cursor c,String name){
        int i=required(c,name);
        if(c.isNull(i))return null;
        if(c.getType(i)!=Cursor.FIELD_TYPE_INTEGER)throw new IllegalArgumentException("Invalid upstream flag");
        long v=c.getLong(i);
        if(v!=0&&v!=1)throw new IllegalArgumentException("Invalid upstream flag");
        return v==1;
    }
    @Override public DisplayRow readDisplay(){
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("Source query on main thread");
        cancellation.throwIfCanceled();
        trace("query_start");
        try(Cursor c=context.getContentResolver().query(Uri.parse(XdripDisplayContract.URI),null,
                XdripDisplayContract.SELECTION,null,null,cancellation)){
            if(c==null){trace("query_null_cursor");return null;}
            if(!c.moveToFirst()){trace("query_empty");return null;}
            int ti=required(c,"timestamp"),vi=required(c,"mgdl"),di=required(c,"delta_name");
            if(c.isNull(ti)||c.getType(ti)!=Cursor.FIELD_TYPE_INTEGER)throw new IllegalArgumentException("Missing timestamp");
            BigDecimal value=null;
            if(!c.isNull(vi)){
                int type=c.getType(vi);
                if(type!=Cursor.FIELD_TYPE_FLOAT&&type!=Cursor.FIELD_TYPE_INTEGER)throw new IllegalArgumentException("Invalid numeric column");
                String raw=c.getString(vi);
                if(raw==null||raw.length()>96)throw new IllegalArgumentException("Numeric column limit");
                value=new BigDecimal(raw);
            }
            String direction=null;
            if(!c.isNull(di)){
                if(c.getType(di)!=Cursor.FIELD_TYPE_STRING)throw new IllegalArgumentException("Invalid direction");
                direction=c.getString(di);
                if(direction.length()>64)throw new IllegalArgumentException("Direction limit");
            }
            DisplayRow row=new DisplayRow(c.getLong(ti),value,direction,flag(c,"isstale"),flag(c,"isreallystale"));
            if(c.moveToNext())throw new IllegalArgumentException("Unexpected extra display row");
            cancellation.throwIfCanceled();return row;
        }catch(RuntimeException e){trace("query_exception_"+e.getClass().getSimpleName());throw e;}
    }
}
