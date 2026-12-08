package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public final class JournalNutritionCapInstrument extends Instrumentation {
    private static final String PACKAGE="org.glukopapa.v4.lite.core.ledgerprobe", PROFILE="nutrition-cap-fixture";
    private static final Instant T=Instant.parse("2026-02-01T12:00:00Z");
    private static final BigDecimal TWO=BigDecimal.valueOf(2), THREE=BigDecimal.valueOf(3);
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}

    private static void check(boolean result,String label){if(!result)throw new AssertionError(label);}
    private static void overflow(WorkingJournalReader.Nutrition n,String label){
        check(n!=null && n.tooMany() && n.meals()==0 && n.carbs()==null && n.protein()==null
            && n.fat()==null && n.energy()==null && n.missing()==null,label);
    }
    private static void exact500(WorkingJournalReader.Nutrition n,String label){
        check(n!=null && !n.tooMany() && n.meals()==500 && n.carbs().compareTo(BigDecimal.valueOf(500))==0
            && n.protein().signum()==0 && n.fat()==null && n.energy().compareTo(BigDecimal.valueOf(1500))==0
            && new WorkingJournalReader.MissingNutrients(0,0,1,0).equals(n.missing()),label);
    }
    private static FactCodec.Meal meal(boolean unknown){
        return new FactCodec.Meal(List.of(new FactCodec.MealLine("row","fixture","manual","v1",FactCodec.Unit.G,BigDecimal.ONE,
            new FactCodec.Nutrients(BigDecimal.ONE,BigDecimal.ZERO,unknown?null:TWO,THREE))),null);
    }

    @Override public void onStart(){
        var context=getTargetContext();var out=new Bundle();
        try{
            check(PACKAGE.equals(context.getPackageName()),"Isolated SQLite probe only");
            check(android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),"Disposable API36 emulator only");
            check(!context.getDatabasePath(CoreFactLedger.DB).exists(),"Refusing existing fixture ledger");
            var scope=new WorkingJournalReader.ReadScope(PROFILE,0);
            var period=new WorkingJournalReader.Query(T,T.plusSeconds(1),1);
            String toVoid;
            try(var ledger=new CoreFactLedger(context)){
                check(ledger.getWritableDatabase().getVersion()==1 && ledger.initializeProfile(PROFILE),"Start fresh ordinary V1");
                var writer=new ConfirmedFactWriter(ledger);
                var owner=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02);
                for(int i=0;i<500;i++){
                    var receipt=writer.confirmMeal(owner,"fixture-"+i,T,T,meal(i==0));
                    check(receipt.status()==CoreFactLedger.Status.COMMITTED,"Fixture appends exactly");
                }
                var ordinary=new WorkingJournalReader(ledger);
                exact500(ordinary.nutrition(scope,ledger.head(PROFILE),period),"Ordinary V1 exact at 500");
                var extra=writer.confirmMeal(owner,"fixture-500",T,T,meal(false));
                check(extra.status()==CoreFactLedger.Status.COMMITTED && extra.revision()==501,"501 raw rows");
                toVoid=extra.factId();
                overflow(ordinary.nutrition(scope,ledger.head(PROFILE),period),"Ordinary V1 suppresses 501");
            }

            CoreFactLedger.registerIsolatedV2((c,db)->{
                try(var sql=c.getAssets().open(WorkingCorrectionMigration.ASSET)){WorkingCorrectionMigration.apply(db,sql);}
            });
            try(var ledger=new CoreFactLedger(context)){
                var db=ledger.getWritableDatabase();
                check(db.getVersion()==2,"Isolated V2 with authentic records");
                var reader=new WorkingJournalReader(ledger,new WorkingCorrectionJournalProjection(()->PROFILE));
                var head=ledger.head(PROFILE);
                overflow(reader.nutrition(scope,head,0,period),"Projected V2 suppresses 501 visible");
                var preview=new WorkingCorrectionPreview(ledger,()->PROFILE,()->1000);
                var writer=new WorkingCorrectionWriter(ledger::getWritableDatabase,preview);
                var command=new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,"void-extra",0),
                    toVoid,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,T,null,null);
                check(writer.confirmed(preview.prepare(command).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Verified void via writer");
                check(head.equals(ledger.head(PROFILE)) && reader.nutrition(scope,head,0,period)==null,"Stale correction sequence denied");
                exact500(reader.nutrition(scope,head,1,period),"501 raw with one verified void yields 500, exact known/zero/unknown");
                db.execSQL("DROP TRIGGER core_correction_receipt_no_delete");
                db.execSQL("DELETE FROM core_correction_receipt WHERE profile_id=? AND fact_id=?",new Object[]{PROFILE,toVoid});
                check(reader.nutrition(scope,head,1,period)==null,"Damaged void fails closed, not a SQL tombstone");
            }
            check(context.deleteDatabase(CoreFactLedger.DB),"Isolated fixture cleanup");
            out.putString("result","PASS");
            out.putString("detail","Ordinary V1 500/501 unchanged; V2 501 active fails; one verified void yields exact 500; stale/damaged denied");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
