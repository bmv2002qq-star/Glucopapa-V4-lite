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
import static org.glukopapa.v4.lite.working.WorkingFactIntake.*;
import static org.glukopapa.v4.lite.working.WorkingFactReviewInbox.Outcome;

public final class FactInboxInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean x,String label) { if(!x) throw new AssertionError(label); }
    private static byte[] meal(String name) {
        var row=new FactCodec.MealLine("row",name,"fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
            new FactCodec.Nutrients(null,null,null,null));
        return WorkingFactPayload.encode(new WorkingFactPayload.MealFact(new FactCodec.Meal(List.of(row),null)));
    }
    @Override public void onStart() {
        var c=getTargetContext();var out=new Bundle();
        try {
            check(c.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"isolated test");
            c.deleteDatabase(CoreFactLedger.DB);
            try(var ledger=new CoreFactLedger(c)) {
                ledger.initializeProfile("p");
                var uid=new AtomicReference<>(new Lease(123,"p",0,ConfirmedFactWriter.Role.M02,1));
                var n=new AtomicLong();
                var now=Instant.parse("2026-01-01T12:00:00Z");
                var box=new WorkingFactReviewInbox(new ConfirmedFactWriter(ledger),()->now,n::get);
                Authorization auth=(op,p,api)->uid.get();
                var op=Operation.COMMIT_MEAL;
                check(box.stageAccepted(null,op,"p",1,"a",now,meal("fixture"))==Outcome.DENIED,"unauthorized offer");
                check(box.stageAccepted(auth,op,"p",1,"a",now,meal("line\nlabel"))==Outcome.INVALID &&
                    box.stageAccepted(auth,op,"p",1,"a",now,meal("hidden\u202E"))==Outcome.INVALID,"no invisible formatting");
                check(box.stageAccepted(auth,op,"p",1,"a",now,meal("fixture"))==Outcome.STAGED,"staged");
                var first=box.currentForNativeUi();
                check(first!=null && box.stageAccepted(auth,op,"p",1,"b",now,meal("other"))==Outcome.BUSY &&
                    box.currentForNativeUi()==first,"no replacement");
                check(ledger.head("p").revision()==0,"stage-only");
                n.addAndGet(120_000);
                check(box.currentForNativeUi()==null &&
                    first.review().confirmFromNativeUi(first.draft()).code()==Code.RESTART,"ttl");
                check(box.stageAccepted(auth,op,"p",1,"c",now,meal("fixture"))==Outcome.STAGED,"new after expiry");
                var second=box.currentForNativeUi();
                box.dismissFromNativeUi(first);
                check(box.currentForNativeUi()==second,"stale callback no effect");
                uid.set(null);
                check(box.currentForNativeUi()==null && ledger.head("p").revision()==0,"revoked offer hidden");
                uid.set(new Lease(123,"p",0,ConfirmedFactWriter.Role.M02,2));
                check(box.stageAccepted(auth,op,"p",1,"d",now,meal("fixture"))==Outcome.STAGED,"new grant");
                var third=box.currentForNativeUi();
                box.dismissFromNativeUi(third);
                check(box.currentForNativeUi()==null &&
                    third.review().confirmFromNativeUi(third.draft()).code()==Code.RESTART && ledger.head("p").revision()==0,
                    "cancel ensures no write");
            }
            check(c.deleteDatabase(CoreFactLedger.DB),"cleanup");
            out.putString("result","PASS");out.putString("detail","staging is not writing; no hidden labels; one offer; stale callback, expiry, revoke and cancel");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError e) {
            c.deleteDatabase(CoreFactLedger.DB);
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
