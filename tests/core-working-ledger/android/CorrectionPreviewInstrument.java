package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import static org.glukopapa.v4.lite.working.WorkingCorrectionPreview.Status.*;

public final class CorrectionPreviewInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
    @Override public void onStart(){
        var c=getTargetContext();var reply=new Bundle();
        try(var ledger=new CoreFactLedger(c)){
            check("org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName()),"Isolated context");
            String p="fixture-owner";ledger.initializeProfile(p);
            var t=Instant.parse("2026-01-02T12:00:00Z");
            var line=new FactCodec.MealLine("r","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                new FactCodec.Nutrients(null,null,null,null));
            var meal=new FactCodec.Meal(List.of(line),null);
            var writer=new ConfirmedFactWriter(ledger);
            var scope=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M02);
            var first=writer.confirmMeal(scope,"first",t,t,meal);
            var clock=new AtomicLong(10);
            var who=new AtomicReference<>(p);
            var review=new WorkingCorrectionPreview(ledger,who::get,clock::get);
            var key=new CorrectionCodec.Key(p,CorrectionCodec.Actor.M01,"change01",0);
            var matching=new CorrectionCodec.Request(key,first.factId(),CorrectionCodec.Actor.M02,
                FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,t,null,null);
            var accepted=review.prepare(matching);
            check(accepted.status()==MATCHED_FOR_PREVIEW_ONLY && first.digest().equals(accepted.ticket().originalDigest())
                && accepted.ticket().original() instanceof WorkingFactPayload.MealFact,"Verified original fact");
            check(review.finishPreview(accepted.ticket())==MATCHED_FOR_PREVIEW_ONLY,"Only preview passed");
            check(review.finishPreview(accepted.ticket())==CLOSED,"One shot");
            var cancelled=review.prepare(matching).ticket();cancelled.close();
            check(review.finishPreview(cancelled)==CLOSED,"Cancelled");
            var expires=review.prepare(matching).ticket();clock.addAndGet(120_000);
            check(review.finishPreview(expires)==EXPIRED,"Expired");
            var ownerChanged=review.prepare(matching).ticket();who.set("foreign");
            check(review.prepare(matching).status()==NO_ACTIVE_SCOPE && review.finishPreview(ownerChanged)==NO_ACTIVE_SCOPE,"Scope changed");
            who.set(p);
            var stale=review.prepare(matching).ticket();
            check(writer.confirmMeal(scope,"other",t,t,meal).revision()==2,"Independent write");
            check(review.finishPreview(stale)==STALE,"Changed revision rejected");
            var wrong=new CorrectionCodec.Request(new CorrectionCodec.Key(p,CorrectionCodec.Actor.M01,"change02",1),first.factId(),
                CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,t,null,null);
            check(review.prepare(wrong).status()==STALE,"Wrong epoch");
            check(ledger.head(p).revision()==2,"No additional journal write");
            var ownerInjection=new CorrectionCodec.Request(key,first.factId(),CorrectionCodec.Actor.M03,
                FactIntent.Kind.INJECTION,1,CorrectionCodec.State.VOIDED,t,null,null);
            check(review.prepare(ownerInjection).status()==TARGET_UNAVAILABLE,"Wrong base owner and kind");
            reply.putString("result","PASS");
            reply.putString("detail","read-only digest-bound correction preview; one shot, expiry, cancel, scope, stale head and original owner; no writes");
            finish(Activity.RESULT_OK,reply);
        }catch(Exception|AssertionError e){reply.putString("result","FAIL");
            reply.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,reply);}
    }
}
