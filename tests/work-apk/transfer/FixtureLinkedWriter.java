package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Installed separately, same disposable signing key, never packaged into CORE. */
public final class FixtureLinkedWriter extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        if(args==null || !"GP4TRANSFER".equals(args.getString("fixture"))) {
            finish(Activity.RESULT_CANCELED,new Bundle());return;
        }
        start();
    }
    @Override public void onStart() {
        var c=getTargetContext();var out=new Bundle();
        try {
            if(Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE)
                || !"org.glukopapa.v4.lite.core".equals(c.getPackageName()))throw new IllegalStateException("Disposable emulator only");
            var p="local-owner";
            var t=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
            try(var ledger=new CoreFactLedger(c)) {
                var head=ledger.head(p);
                if(head==null || head.epoch()!=0 || head.revision()!=0)throw new IllegalStateException("Empty initialized fixture only");
                var writer=new ConfirmedFactWriter(ledger);
                var owner=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M02);
                var injector=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M03);
                var line=new FactCodec.MealLine("r","tracefixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                var meal=writer.confirmMeal(owner,"transfer-fixture-meal",t,t,new FactCodec.Meal(List.of(line),null));
                var shot=writer.confirmInjection(injector,"transfer-fixture-injection",t,t,
                    new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
                if(meal.revision()!=1 || shot.revision()!=2)throw new IllegalStateException("Fixture insert");
            }
            out.putString("result","PASS");finish(Activity.RESULT_OK,out);
        } catch(RuntimeException e) {
            out.putString("result","FAIL");out.putString("phase",e.getMessage());finish(Activity.RESULT_CANCELED,out);
        }
    }
}
