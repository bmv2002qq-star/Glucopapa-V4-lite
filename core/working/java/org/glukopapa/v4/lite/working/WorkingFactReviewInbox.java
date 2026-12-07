package org.glukopapa.v4.lite.working;

import android.content.Context;
import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.*;

/** Single-waiting-offer inbox for one authorized local owner. Only stageFromBinder
 * may face an IPC wrapper. UI handles and writer are not callable through that wrapper. */
final class WorkingFactReviewInbox {
    enum Outcome { STAGED, DENIED, INVALID, BUSY }
    static final class Offer {
        private final WorkingFactReview control;
        private final WorkingFactReview.Draft draft;
        private Offer(WorkingFactReview control,WorkingFactReview.Draft draft) {
            this.control=control;this.draft=draft;
        }
        WorkingFactReview review() { return control; }
        WorkingFactReview.Draft draft() { return draft; }
    }

    private final ConfirmedFactWriter writer;
    private final Supplier<Instant> utc;
    private final LongSupplier elapsed;
    private Offer open;
    WorkingFactReviewInbox(ConfirmedFactWriter writer,Supplier<Instant> utc,LongSupplier elapsed) {
        this.writer=Objects.requireNonNull(writer);this.utc=Objects.requireNonNull(utc);
        this.elapsed=Objects.requireNonNull(elapsed);
    }

    /** Called on the true incoming Binder thread before any dispatch. Does not save facts. */
    Outcome stageFromBinder(Context context,WorkingIpcGate.RegistryStore registry,DeferredFactAuthorization.OwnerState owner,
            Operation op,String profile,int api,String request,Instant occurred,byte[] payload) {
        var authorization=AndroidWorkingCaller.captureForFactReview(context,registry,owner,op,profile,api);
        return stageAccepted(authorization,op,profile,api,request,occurred,payload);
    }

    synchronized Outcome stageAccepted(Authorization authorization,Operation op,String profile,int api,
            String request,Instant occurred,byte[] payload) {
        if(authorization==null) return Outcome.DENIED;
        var intake=new WorkingFactIntake(authorization,writer,utc);
        if(intake.reviewLease(op,profile,api)==null) return Outcome.DENIED;
        if(currentForNativeUi()!=null) return Outcome.BUSY;
        var review=new WorkingFactReview(intake,utc,elapsed);
        var draft=review.preview(op,profile,api,request,occurred,payload);
        if(draft==null) return Outcome.INVALID;
        open=new Offer(review,draft);
        return Outcome.STAGED;
    }

    synchronized Offer currentForNativeUi() {
        if(open!=null && !open.control.visible(open.draft)) open=null;
        return open;
    }

    synchronized void dismissFromNativeUi(Offer selected) {
        if(open==null || selected!=open) return;
        open.control.discard(open.draft);
        open=null;
    }
}
