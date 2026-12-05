package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.content.pm.PackageManager;
import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import org.glukopapa.v4.lite.contract.Probe;

/** Read-only package inventory; package installation does not imply permission or clinical readiness. */
final class ModuleInventory{
    enum Status { ABSENT, UNTRUSTED, INCOMPATIBLE, INSTALLED }
    record Spec(String id,String title,String pkg){}
    record Entry(Spec spec,Status status,long version,String versionName){}
    static final List<Spec> SPECS=List.of(
        new Spec("M01","Журнал",Probe.M01),
        new Spec("M02","Моя тарелка","org.glukopapa.v4.lite.g0.m02"),
        new Spec("M03","Инсулин","org.glukopapa.v4.lite.g0.m03"),
        new Spec("M04","COB","org.glukopapa.v4.lite.g0.m04"),
        new Spec("M05","IOB","org.glukopapa.v4.lite.g0.m05"),
        new Spec("M06","Калькулятор","org.glukopapa.v4.lite.g0.m06"));
    static List<Entry> read(Context context){
        var pm=context.getPackageManager();
        var out=new ArrayList<Entry>();
        int flags=PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA;
        android.content.pm.Signature[] trusted;
        try{
            var own=pm.getPackageInfo(Probe.CORE,flags);
            trusted=own.signingInfo==null?null:own.signingInfo.getApkContentsSigners();
        }catch(PackageManager.NameNotFoundException e){throw new IllegalStateException("CORE identity unavailable",e);}
        for(var spec:SPECS){
            try{
                var p=pm.getPackageInfo(spec.pkg(),flags);
                var actual=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
                Status state;
                if(trusted==null||actual==null||trusted.length!=1||actual.length!=1||!Arrays.equals(trusted,actual))
                    state=Status.UNTRUSTED;
                else if(p.applicationInfo==null||p.applicationInfo.metaData==null||
                    p.applicationInfo.minSdkVersion>android.os.Build.VERSION.SDK_INT||
                    !Probe.compatible(p.applicationInfo.metaData.getInt(Probe.META_MIN,-1),p.applicationInfo.metaData.getInt(Probe.META_MAX,-1)))
                    state=Status.INCOMPATIBLE;
                else state=Status.INSTALLED;
                out.add(new Entry(spec,state,p.getLongVersionCode(),p.versionName));
            }catch(PackageManager.NameNotFoundException e){out.add(new Entry(spec,Status.ABSENT,0,null));}
        }
        return List.copyOf(out);
    }
    static String label(Entry e){
        return switch(e.status()){
            case ABSENT->"Не установлен";
            case UNTRUSTED->"Недоверенная подпись";
            case INCOMPATIBLE->"Несовместимая версия API";
            case INSTALLED->"Установлен · "+e.versionName()+" ("+e.version()+")";
        };
    }
}
