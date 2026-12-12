package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.DatabaseUtils;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Installed only as a separate, disposable instrumentation package. */
public final class Fixture extends Instrumentation {
    private String mode;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        mode=args.getString("mode");
        start();
    }
    @Override public void onStart() {
        var out=new Bundle();
        try {
            var c=getTargetContext();
            if(android.os.Build.VERSION.SDK_INT!=36 || !"ranchu".equals(android.os.Build.HARDWARE)
                || !"org.glukopapa.v4.lite.core".equals(c.getPackageName()) || !new WorkingOwnerState(c).ready())
                throw new IllegalStateException("Expected an initialized disposable CORE");
            String profile=WorkingOwnerState.PROFILE;
            try(var ledger=new CoreFactLedger(c)){
                var head=ledger.head(profile);
                if(head==null || head.epoch()!=0)throw new IllegalStateException("Unexpected generation");
                if("seed".equals(mode)){
                    if(head.revision()!=0)throw new IllegalStateException("Expected empty fixture");
                    var writer=new ConfirmedFactWriter(ledger);
                    var mealScope=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02);
                    var shotScope=new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M03);
                    var t=Instant.now();
                    var meal=new FactCodec.Meal(List.of(new FactCodec.MealLine("row","SyntheticMeal","manual","v1",
                        FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null))),null);
                    var first=writer.confirmMeal(mealScope,"fixture-meal",t,t,meal);
                    if(first.status()!=CoreFactLedger.Status.COMMITTED)throw new IllegalStateException("Meal rejected");
                    var shot=new FactCodec.Injection("SyntheticShot",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,first.factId());
                    if(writer.confirmInjection(shotScope,"fixture-shot",t,t,shot).status()!=CoreFactLedger.Status.COMMITTED)
                        throw new IllegalStateException("Injection rejected");
                } else if(!"inspect".equals(mode))throw new IllegalArgumentException("Unknown mode");
                var db=ledger.getReadableDatabase();
                db.beginTransactionNonExclusive();
                try {
                    if(ledger.head(profile).revision()!=2 || DatabaseUtils.queryNumEntries(db,"core_fact")!=2
                        || DatabaseUtils.queryNumEntries(db,"core_correction_event")!=0
                        || DatabaseUtils.queryNumEntries(db,"core_correction_receipt")!=0)
                        throw new IllegalStateException("Unexpected fact or correction count");
                    try(var rows=db.rawQuery("SELECT m.fact_id,i.fact_id,m.request_digest,i.request_digest FROM core_fact m JOIN core_fact i ON i.profile_id=m.profile_id AND i.meal_fact_id=m.fact_id WHERE m.profile_id=? AND m.request_id='fixture-meal' AND i.request_id='fixture-shot'",new String[]{profile})){
                        if(!rows.moveToFirst())throw new IllegalStateException("Missing exact link");
                        out.putString("snapshot",String.join("/",rows.getString(0),rows.getString(1),rows.getString(2),rows.getString(3)));
                    }
                }finally{db.endTransaction();}
            }
            finish(Activity.RESULT_OK,out);
        } catch(Exception ex){out.putString("error",ex.toString());finish(Activity.RESULT_CANCELED,out);}
    }
}
