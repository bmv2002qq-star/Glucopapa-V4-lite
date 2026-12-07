package org.glukopapa.v4.lite.working;

import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.*;

/** CORE-owned confirmation only. No IPC exposure and no dependency on an untrusted preview string. */
final class WorkingFactReview {
    private static final long LIFETIME_MS=120_000;
    private final WorkingFactIntake intake;
    private final Supplier<Instant> utc;
    private final LongSupplier elapsed;
    private Draft active;

    static final class Draft {
        private final Operation op;
        private final String request;
        private final Instant occurred;
        private final byte[] canonical;
        private final Lease lease;
        private final long expires;
        private final WorkingFactPayload.Payload data;
        private Draft(Operation op,String request,Instant occurred,byte[] canonical,Lease lease,long expires,
                WorkingFactPayload.Payload data) {
            this.op=op;this.request=request;this.occurred=occurred;this.canonical=canonical;
            this.lease=lease;this.expires=expires;this.data=data;
        }
        WorkingFactPayload.Payload data() { return data; }
        Instant occurred() { return occurred; }
    }
    WorkingFactReview(WorkingFactIntake intake,Supplier<Instant> utc,LongSupplier elapsed) {
        this.intake=Objects.requireNonNull(intake);this.utc=Objects.requireNonNull(utc);
        this.elapsed=Objects.requireNonNull(elapsed);
    }
    synchronized Draft preview(Operation op,String profile,int api,String request,Instant occurred,byte[] bytes) {
        Lease l=intake.reviewLease(op,profile,api);
        if(l==null || bytes==null || bytes.length>131_072 || occurred==null || occurred.isAfter(utc.get()) ||
            request==null || request.length()>128 || !request.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"))
            return null;
        try {
            byte[] snapshot=bytes.clone();
            var data=WorkingFactPayload.decode(snapshot);
            if(!WorkingFactPayload.supportedSubmission(data)) return null;
            if((op==Operation.COMMIT_MEAL && !(data instanceof WorkingFactPayload.MealFact)) ||
               (op==Operation.COMMIT_INJECTION && !(data instanceof WorkingFactPayload.InjectionFact))) return null;
            if(!canRender(data)) return null;
            active=new Draft(op,request,occurred,snapshot,l,elapsed.getAsLong()+LIFETIME_MS,data);
            return active;
        } catch (IllegalArgumentException e) { return null; }
    }
    synchronized boolean visible(Draft draft) {
        if(draft==null || active!=draft) return false;
        if(elapsed.getAsLong()>=draft.expires) { active=null; return false; }
        var now=intake.reviewLease(draft.op,draft.lease.profile(),1);
        if(now==null || now.uid()!=draft.lease.uid() || now.grant()!=draft.lease.grant() ||
           now.epoch()!=draft.lease.epoch() || now.role()!=draft.lease.role()) {
            active=null; return false;
        }
        return true;
    }
    private static boolean canRender(WorkingFactPayload.Payload data) {
        if(data instanceof WorkingFactPayload.MealFact m)
            return m.meal().items().stream().allMatch(line->displaySafe(line.productId()));
        return data instanceof WorkingFactPayload.InjectionFact i && displaySafe(i.injection().medicationId());
    }
    private static boolean displaySafe(String id) {
        return id.codePoints().noneMatch(cp->{
            int t=Character.getType(cp);
            return t==Character.CONTROL || t==Character.FORMAT || t==Character.LINE_SEPARATOR ||
                t==Character.PARAGRAPH_SEPARATOR;
        });
    }
    synchronized void discard(Draft draft) { if(active==draft) active=null; }
    synchronized Reply confirmFromNativeUi(Draft draft) {
        if(draft==null || active!=draft) return Reply.empty(Code.RESTART);
        active=null;
        if(elapsed.getAsLong()>=draft.expires) return Reply.empty(Code.RESTART);
        return intake.submitReviewed(draft.op,draft.request,draft.occurred,utc.get(),draft.canonical,draft.lease);
    }
}
