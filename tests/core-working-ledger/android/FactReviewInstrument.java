package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.*;

public final class FactReviewInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean yes,String message) { if(!yes) throw new AssertionError(message); }
    @Override public void onStart() {
        var c=getTargetContext();
        var out=new Bundle();
        try {
            check(c.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"isolated only");
            c.deleteDatabase(CoreFactLedger.DB);
            var screen=startActivitySync(new Intent(c,FactReviewActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try(var ledger=new CoreFactLedger(c)) {
                ledger.initializeProfile("p");
                var role=ConfirmedFactWriter.Role.M02;
                var issued=new AtomicReference<>(new Lease(1000,"p",0,role,1));
                var wall=Instant.parse("2026-01-01T12:00:00Z");
                var elapsed=new AtomicLong();
                var intake=new WorkingFactIntake((a,p,v)->issued.get(),new ConfirmedFactWriter(ledger),()->wall);
                var review=new WorkingFactReview(intake,()->wall,elapsed::get);
                var item=new FactCodec.MealLine("row","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                var bytes=WorkingFactPayload.encode(new WorkingFactPayload.MealFact(new FactCodec.Meal(List.of(item),null)));
                var code=Operation.COMMIT_MEAL;
                var discarded=review.preview(code,"p",1,"cancel",wall,bytes);
                runOnMainSync(()->{
                    var dialog=WorkingFactReviewDialog.show(screen,review,discarded,Runnable::run,r->{});
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                });
                waitForIdleSync();
                check(review.confirmFromNativeUi(discarded).code()==Code.RESTART && ledger.head("p").revision()==0,"Cancel");
                var expired=review.preview(code,"p",1,"old",wall,bytes);
                elapsed.addAndGet(120_000);
                check(review.confirmFromNativeUi(expired).code()==Code.RESTART && ledger.head("p").revision()==0,"Expiry");
                var changed=review.preview(code,"p",1,"changed",wall,bytes);
                issued.set(new Lease(1000,"p",0,role,2));
                check(review.confirmFromNativeUi(changed).code()==Code.RESTART && ledger.head("p").revision()==0,"Changed grant");
                var good=review.preview(code,"p",1,"saved",wall,bytes);
                java.util.Arrays.fill(bytes,(byte)0);
                check(WorkingFactReviewDialog.describe(good).contains("fixture: 1 г"),"Frozen summary");
                check(ledger.head("p").revision()==0,"No write before confirmation");
                var reply=new AtomicReference<Reply>();
                runOnMainSync(()->{
                    var dialog=WorkingFactReviewDialog.show(screen,review,good,Runnable::run,reply::set);
                    check((dialog.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0,"Secure review");
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                });
                waitForIdleSync();
                check(reply.get()!=null && reply.get().code()==Code.OK &&
                    intake.receipt("p",1,"saved").equals(reply.get()) &&
                    ledger.head("p").revision()==1,"Saved exactly one receipt");
                check(review.confirmFromNativeUi(good).code()==Code.RESTART && ledger.head("p").revision()==1,"One-shot");
            }
            runOnMainSync(screen::finish);
            check(c.deleteDatabase(CoreFactLedger.DB),"cleanup");
            out.putString("result","PASS");out.putString("detail","native confirm; immutable preview; cancel, expiry, revoked grant, one-shot durable receipt, secure dialog");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError e) {
            c.deleteDatabase(CoreFactLedger.DB);
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
