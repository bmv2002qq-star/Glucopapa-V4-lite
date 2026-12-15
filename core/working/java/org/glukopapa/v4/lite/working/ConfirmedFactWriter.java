package org.glukopapa.v4.lite.working;

import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactCodec;

/**
 * In-process adapter for validated, explicitly confirmed facts only.
 * There is no Android component or remote entry point here. The future CORE caller
 * must construct VerifiedScope from its own role-and-profile authorization, never IPC fields.
 */
final class ConfirmedFactWriter {
    enum Role { M02, M03 }
    record VerifiedScope(String profile, long epoch, Role role) {
        VerifiedScope {
            Objects.requireNonNull(role);
            new CoreFactLedger.Scope(profile, role.name(), epoch, "scope-check");
        }
        CoreFactLedger.Scope key(String requestId) {
            return new CoreFactLedger.Scope(profile, role.name(), epoch, requestId);
        }
    }
    private final CoreFactLedger ledger;
    ConfirmedFactWriter(CoreFactLedger ledger) { this.ledger = Objects.requireNonNull(ledger); }
    CoreFactLedger.Receipt confirmMeal(VerifiedScope scope, String requestId, Instant occurred,
                                        Instant confirmed, FactCodec.Meal meal) {
        require(scope, Role.M02);
        chronology(occurred, confirmed);
        return ledger.append(new CoreFactLedger.Command(scope.key(requestId), CoreFactLedger.Kind.MEAL,
            occurred, confirmed, null, WorkingFactPayload.encode(new WorkingFactPayload.MealFact(meal))));
    }
    CoreFactLedger.Receipt confirmInjection(VerifiedScope scope, String requestId, Instant occurred,
                                             Instant confirmed, FactCodec.Injection injection) {
        return confirmInjection(scope,requestId,occurred,confirmed,injection,null);
    }
    CoreFactLedger.Receipt confirmInjection(VerifiedScope scope,String requestId,Instant occurred,
            Instant confirmed,FactCodec.Injection injection,CoreFactLedger.MealLinkFence fence){
        require(scope, Role.M03);
        chronology(occurred, confirmed);
        return ledger.append(new CoreFactLedger.Command(scope.key(requestId), CoreFactLedger.Kind.INJECTION,
            occurred, confirmed, Objects.requireNonNull(injection).mealFactId(),
            WorkingFactPayload.encode(new WorkingFactPayload.InjectionFact(injection))),fence);
    }
    CoreFactLedger.Receipt receipt(VerifiedScope scope, String requestId) {
        return ledger.lookup(scope.key(requestId));
    }
    private static void require(VerifiedScope scope, Role role) {
        if (scope == null || scope.role() != role) throw new SecurityException("Fact role rejected");
    }
    private static void chronology(Instant occurred, Instant confirmed) {
        if (occurred == null || confirmed == null || occurred.isAfter(confirmed) ||
            !utc(occurred) || !utc(confirmed)) throw new IllegalArgumentException("Invalid confirmation time");
    }
    private static boolean utc(Instant value) {
        return value.toString().matches("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z");
    }
}
