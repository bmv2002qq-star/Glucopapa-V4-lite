package org.glukopapa.v4.lite.working;

import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;
import static org.glukopapa.v4.lite.working.ConfirmedFactWriter.Role;

/** Internal CORE intake. There is no exported writer. The adapter building Authorization
 * must use the authenticated caller / current CORE registry and hold the owner-state lock
 * through the entire call. Request fields do not confer profile, role, epoch or permissions. */
final class WorkingFactIntake {
    enum Operation { COMMIT_MEAL, COMMIT_INJECTION, RECEIPT }
    enum Code { OK, DENIED, INVALID, RESTART, CONFLICT, NOT_FOUND, UNAVAILABLE }
    record Lease(int uid, String profile, long epoch, Role role, long grant) {
        Lease {
            if(uid<=0 || grant<=0) throw new IllegalArgumentException("Invalid owner grant");
            new ConfirmedFactWriter.VerifiedScope(profile,epoch,role);
        }
        ConfirmedFactWriter.VerifiedScope scope() { return new ConfirmedFactWriter.VerifiedScope(profile,epoch,role); }
    }
    interface Authorization { Lease authorize(Operation operation,String profile,int api); }
    record Reply(Code code,String id,long revision,String digest,boolean rejectedMealLink) {
        Reply(Code code,String id,long revision,String digest){this(code,id,revision,digest,false);}
        static Reply empty(Code code) { return new Reply(code,null,0,null); }
    }
    private final Authorization authorization;
    private final ConfirmedFactWriter writer;
    private final Supplier<Instant> now;
    WorkingFactIntake(Authorization authorization,ConfirmedFactWriter writer,Supplier<Instant> now) {
        this.authorization=Objects.requireNonNull(authorization);
        this.writer=Objects.requireNonNull(writer);
        this.now=Objects.requireNonNull(now);
    }

    Reply submit(Operation op,String profile,int api,String request,boolean explicitlyConfirmed,
            Instant occurred,Instant confirmed,byte[] frozenPayload) {
        return submitWithExpected(op,profile,api,request,explicitlyConfirmed,occurred,confirmed,frozenPayload,null);
    }

    Lease reviewLease(Operation op,String profile,int api) {
        return op==Operation.COMMIT_MEAL || op==Operation.COMMIT_INJECTION ? allowed(op,profile,api):null;
    }

    Reply submitReviewed(Operation op,String request,Instant occurred,Instant confirmed,byte[] frozenPayload,Lease expected) {
        if(expected==null) return Reply.empty(Code.DENIED);
        return submitWithExpected(op,expected.profile(),1,request,true,occurred,confirmed,frozenPayload,expected);
    }

    private Reply submitWithExpected(Operation op,String profile,int api,String request,boolean explicitlyConfirmed,
            Instant occurred,Instant confirmed,byte[] frozenPayload,Lease expected) {
        if(op!=Operation.COMMIT_MEAL && op!=Operation.COMMIT_INJECTION) return Reply.empty(Code.DENIED);
        Lease lease=allowed(op,profile,api);
        if(expected!=null && !sameLease(expected,lease)) return Reply.empty(Code.RESTART);
        if(lease==null || !explicitlyConfirmed) return Reply.empty(Code.DENIED);
        if(!validId(request) || occurred==null || confirmed==null || occurred.isAfter(confirmed)
            || confirmed.isAfter(now.get()) || frozenPayload==null || frozenPayload.length>131_072)
            return Reply.empty(Code.INVALID);
        try {
            var fact=WorkingFactPayload.decode(frozenPayload.clone());
            if(!WorkingFactPayload.supportedSubmission(fact)) return Reply.empty(Code.INVALID);
            if((op==Operation.COMMIT_MEAL && !(fact instanceof WorkingFactPayload.MealFact))
                || (op==Operation.COMMIT_INJECTION && !(fact instanceof WorkingFactPayload.InjectionFact)))
                return Reply.empty(Code.INVALID);
            if(!sameLease(lease,allowed(op,profile,api))) return Reply.empty(Code.RESTART);
            if(fact instanceof WorkingFactPayload.MealFact m)
                return result(writer.confirmMeal(lease.scope(),request,occurred,confirmed,m.meal()));
            var i=(WorkingFactPayload.InjectionFact)fact;
            return result(writer.confirmInjection(lease.scope(),request,occurred,confirmed,i.injection()));
        } catch(IllegalArgumentException e) { return Reply.empty(Code.INVALID); }
        catch(android.database.sqlite.SQLiteException e) { return Reply.empty(Code.UNAVAILABLE); }
    }

    Reply receipt(String profile,int api,String request) {
        Lease lease=allowed(Operation.RECEIPT,profile,api);
        if(lease==null) return Reply.empty(Code.DENIED);
        if(!validId(request)) return Reply.empty(Code.INVALID);
        try {
            var answer=writer.receipt(lease.scope(),request);
            if(!sameLease(lease,allowed(Operation.RECEIPT,profile,api))) return Reply.empty(Code.RESTART);
            return result(answer);
        } catch(android.database.sqlite.SQLiteException e) { return Reply.empty(Code.UNAVAILABLE); }
    }

    private Lease allowed(Operation op,String profile,int api) {
        if(api!=1 || !validId(profile)) return null;
        Lease l=authorization.authorize(op,profile,api);
        if(l==null || !profile.equals(l.profile())) return null;
        if((op==Operation.COMMIT_MEAL && l.role()!=Role.M02) ||
           (op==Operation.COMMIT_INJECTION && l.role()!=Role.M03)) return null;
        return l;
    }

    private static boolean sameLease(Lease expected,Lease seen) {
        return seen!=null && expected.uid()==seen.uid() && expected.epoch()==seen.epoch()
            && expected.grant()==seen.grant() && expected.role()==seen.role()
            && expected.profile().equals(seen.profile());
    }
    private static boolean validId(String value) {
        return value!=null && value.length()<=128 && value.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    }
    private static Reply result(CoreFactLedger.Receipt r) {
        return switch(r.status()) {
            case COMMITTED -> new Reply(Code.OK,r.factId(),r.revision(),r.digest());
            case STALE_EPOCH, PROFILE_ABSENT -> Reply.empty(Code.RESTART);
            case CONFLICT -> Reply.empty(Code.CONFLICT);
            // Keep generic INVALID for callers; the private CORE screen can explain this denial.
            case INVALID_MEAL_LINK -> new Reply(Code.INVALID,null,0,null,true);
            case NOT_FOUND -> Reply.empty(Code.NOT_FOUND);
        };
    }
}
