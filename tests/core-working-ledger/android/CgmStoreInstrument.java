package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.util.List;

public final class CgmStoreInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    private static WorkingCgmStore.Sample sample(String id,String raw,WorkingCgmStore.Unit unit,long measured,long received){
        return new WorkingCgmStore.Sample(id,new BigDecimal(raw),unit,measured,received);
    }
    @Override public void onStart() {
        var c=getTargetContext();var out=new Bundle();
        try {
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Disposable package only");
            var pin=new WorkingCgmStore.Source("test.source","test.source.data","a".repeat(64),1,"fixture-release-1","1".repeat(64));
            var sameCodeOtherRelease=new WorkingCgmStore.Source(pin.pkg(),pin.authority(),pin.certificate(),pin.version(),"fixture-other-release",pin.apkDigest());
            var sameNameOtherApk=new WorkingCgmStore.Source(pin.pkg(),pin.authority(),pin.certificate(),pin.version(),pin.release(),"2".repeat(64));
            var updated=new WorkingCgmStore.Source(pin.pkg(),pin.authority(),pin.certificate(),2,"fixture-release-2","1".repeat(64));
            var other=new WorkingCgmStore.Source(pin.pkg(),pin.authority(),"b".repeat(64),1,"fixture-release-1","1".repeat(64));
            var independent=new WorkingCgmStore.Source("another.source","another.source.data","c".repeat(64),1,"fixture-release-1","1".repeat(64));
            var mg=WorkingCgmStore.Unit.MG_DL;var mmol=WorkingCgmStore.Unit.MMOL_L;
            var first=sample("event-01","123.45",mg,1_000,1_100);
            var second=sample("event-02","4.001",mmol,1_500,1_900);
            var third=sample("event-03","4.002",mmol,1_500,2_000);
            try(var db=new WorkingCgmStore(c)) {
                check(db.window("alpha",pin,1,4_000,10).equals(new WorkingCgmStore.LocalWindow(List.of(),false)),"No demo points");
                check(db.remember("alpha",pin,second)==WorkingCgmStore.Disposition.INSERTED,"Newest insert");
                check(db.remember("alpha",pin,first)==WorkingCgmStore.Disposition.INSERTED,"Out of order");
                check(db.remember("alpha",pin,third)==WorkingCgmStore.Disposition.INSERTED,"Measurement tie");
                check(db.remember("beta",pin,first)==WorkingCgmStore.Disposition.INSERTED,"Distinct profile");
                check(db.remember("alpha",independent,first)==WorkingCgmStore.Disposition.INSERTED,"Distinct upstream key");
            }
            try(var db=new WorkingCgmStore(c)) {
                check(db.remember("alpha",pin,sample("event-01","123.450",mg,1_000,1_200))==
                    WorkingCgmStore.Disposition.DUPLICATE,"Retry without changing first receipt time");
                check(db.remember("alpha",pin,sample("event-01","124",mg,1_000,1_100))==
                    WorkingCgmStore.Disposition.CONFLICT,"Changed value denied");
                check(db.remember("alpha",updated,first)==WorkingCgmStore.Disposition.CONFLICT,"Changed version denied");
                check(db.remember("alpha",sameCodeOtherRelease,first)==WorkingCgmStore.Disposition.CONFLICT,"Same code different release denied");
                check(db.remember("alpha",sameNameOtherApk,first)==WorkingCgmStore.Disposition.CONFLICT,"Same name different APK denied");
                check(db.window("alpha",sameCodeOtherRelease,1,4_000,20).samples().isEmpty(),"Exact release isolation");
                check(db.window("alpha",sameNameOtherApk,1,4_000,20).samples().isEmpty(),"Exact APK isolation");
                check(db.window("alpha",pin,1,4_000,3).equals(new WorkingCgmStore.LocalWindow(List.of(third,second,first),false)),"Ordering and exact values over restart");
                check(db.window("alpha",pin,1_000,1_500,1).equals(new WorkingCgmStore.LocalWindow(List.of(first),false)),"Half-open window");
                check(db.window("alpha",pin,1,4_000,1).equals(new WorkingCgmStore.LocalWindow(List.of(third),true)),"Limit and tie");
                check(db.window("beta",pin,1,4_000,20).samples().equals(List.of(first)),"Profile isolation");
                check(db.window("alpha",other,1,4_000,20).samples().isEmpty(),"Signer isolation");
                check(db.window("alpha",independent,1,4_000,20).samples().equals(List.of(first)),"Provider isolation");
                check(db.window("alpha",updated,1,4_000,20).samples().isEmpty(),"Version isolation");
                try{sample("future","7",mg,2_000,1_000);throw new AssertionError("Future input accepted");}
                catch(IllegalArgumentException expected){}
            }
            out.putString("result","PASS");
            out.putString("detail","Empty start; exact original units and time; restart; bounded ordering with explicit local truncation; duplicate/conflict, profile/signer/code/full release/APK isolation; no source wired");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
