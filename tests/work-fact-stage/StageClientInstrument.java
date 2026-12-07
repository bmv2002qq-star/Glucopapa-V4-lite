package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.net.Uri;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class StageClientInstrument extends Instrumentation {
    private static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.core.factstageprobe.offer");
    private boolean denied,flow;
    @Override public void onCreate(Bundle args) { super.onCreate(args);denied="yes".equals(args.getString("deny"));flow="yes".equals(args.getString("flow"));start(); }
    private void check(String want,String method,String profile,byte[] data) {
        var b=new Bundle();
        b.putInt("api",1);b.putString("profile",profile);b.putString("request","probe-request");
        b.putString("occurred",Instant.now().minusSeconds(1).toString());b.putByteArray("fact",data);
        b.putBoolean("confirmed",true);
        var r=getTargetContext().getContentResolver().call(URI,method,null,b);
        if(r==null || r.size()!=1 || !want.equals(r.getString("code"))) throw new AssertionError("expected "+want+" at "+method);
    }
    @Override public void onStart() {
        var out=new Bundle();
        try {
            boolean meal=getTargetContext().getPackageName().endsWith(".m02");
            var row=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            byte[] m=WorkingFactPayload.encode(new WorkingFactPayload.MealFact(new FactCodec.Meal(List.of(row),null)));
            byte[] i=WorkingFactPayload.encode(new WorkingFactPayload.InjectionFact(new FactCodec.Injection(
                "fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,null)));
            var same=meal?"offerMeal.v1":"offerInjection.v1";
            var other=meal?"offerInjection.v1":"offerMeal.v1";
            if(flow) check("STAGED",same,"probe",meal?m:i);
            else {
                check("DENIED","confirm.v1","probe",meal?m:i);
                check("DENIED",other,"probe",meal?i:m);
                check("DENIED",same,"foreign",meal?m:i);
                check(denied?"DENIED":"STAGED",same,"probe",meal?m:i);
                if(!denied)check("BUSY",same,"probe",meal?m:i);
            }
            out.putString("result","PASS");
            out.putString("detail",denied?"incorrect APK signer denied":"authenticated role may stage; no confirm endpoint, foreign profile and wrong role denied");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError e) {
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
