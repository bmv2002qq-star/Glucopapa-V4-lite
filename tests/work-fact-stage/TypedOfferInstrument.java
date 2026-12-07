package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;

public final class TypedOfferInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args);start(); }
    @Override public void onStart() {
        var c=getTargetContext();var out=new Bundle();
        try {
            var t=Instant.now().minusSeconds(1);
            var row=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var plan=meal("probe",t,new FactCodec.Meal(List.of(row),null));
            var injection=injection("probe",t,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,null));
            boolean m02=c.getPackageName().equals("org.glukopapa.v4.lite.m02");
            var selected=m02?plan:injection;
            var pin=new CoreEndpoint("org.glukopapa.v4.lite.core.factstageprobe.offer","org.glukopapa.v4.lite.core.factstageprobe",TypedCorePin.SHA);
            var wrong=new CoreEndpoint(pin.authority(),pin.packageName(),"0".repeat(64));
            if(offer(c,wrong,selected)!=State.DENIED || offer(c,pin,m02?injection:plan)!=State.DENIED)
                throw new AssertionError("Reject wrong CORE signer and module kind before sending");
            var restored=restore(selected.kind(),selected.requestId(),selected.profile(),selected.occurred(),selected.canonicalCopy());
            if(offer(c,pin,restored)!=State.STAGED) throw new AssertionError("Expected staging only");
            out.putString("detail","wrong CORE signer refused, role mismatch refused, restored typed proposal accepted for review");
            out.putString("result","PASS");finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError e) {
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);
        }
    }
}
