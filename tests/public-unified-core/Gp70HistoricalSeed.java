package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;

final class Gp70HistoricalSeed {
    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT == 36 && "ranchu".equals(Build.HARDWARE)
            && (c.getApplicationInfo().flags & ApplicationInfo.FLAG_TEST_ONLY)!=0;
    }
    static boolean seed(Context c) {
        if(!allowed(c) || !new WorkingOwnerState(c).ready()) return false;
        final String profile=WorkingOwnerState.PROFILE;
        final java.time.Instant when=java.time.Instant.now();
        try(var ledger=new CoreFactLedger(c)){
            var head=ledger.head(profile);
            if(head==null || head.revision()!=0) return false;
            var writer=new ConfirmedFactWriter(ledger);
            var mealScope=new ConfirmedFactWriter.VerifiedScope(profile,head.epoch(),ConfirmedFactWriter.Role.M02);
            var injectionScope=new ConfirmedFactWriter.VerifiedScope(profile,head.epoch(),ConfirmedFactWriter.Role.M03);
            var mealFact=new org.glukopapa.v4.lite.contract.FactCodec.Meal(java.util.List.of(
                new org.glukopapa.v4.lite.contract.FactCodec.MealLine("row","GP70SyntheticMeal","manual","v1",
                    org.glukopapa.v4.lite.contract.FactCodec.Unit.G,java.math.BigDecimal.ONE,
                    new org.glukopapa.v4.lite.contract.FactCodec.Nutrients(null,null,null,null))),null);
            var meal=writer.confirmMeal(mealScope,"gp70-meal",when,when,mealFact);
            if(meal.status()!=CoreFactLedger.Status.COMMITTED || meal.revision()!=1)return false;
            var injectionFact=new org.glukopapa.v4.lite.contract.FactCodec.Injection("GP70SyntheticEntry",
                org.glukopapa.v4.lite.contract.FactCodec.InsulinClass.RAPID,java.math.BigDecimal.ONE,meal.factId());
            var injection=writer.confirmInjection(injectionScope,"gp70-second",when,when,injectionFact);
            return injection.status()==CoreFactLedger.Status.COMMITTED && injection.revision()==2;
        }catch(RuntimeException unavailable){return false;}
    }
}
