package org.glukopapa.v4.lite.core;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.security.AccessPolicy;
import org.glukopapa.v4.lite.security.AccessPolicy.*;

/** Typed TEST-only boundary. Trusted context must originate in CORE, not a decoded client request.
 * No treatment calculation, no Android endpoint and no actual medical storage.
 */
public final class FactService {
    public sealed interface Payload permits MealInput,InjectionInput {}
    public record MealInput(FactCodec.Meal meal,FactCodec.Nutrients declaredTotals) implements Payload {}
    public record InjectionInput(FactCodec.Injection injection) implements Payload {}
    public record Submit(String requestId,String profile,long epoch,Instant occurred,Instant confirmed,Payload payload) {}
    public record Lookup(String requestId,String profile,long epoch) {}
    public record Caller(Identity identity,Registry registry) {}
    public record Validated(FactIntent.Key key,FactIntent.Kind kind,String digest,Instant occurred,
                            Instant confirmed,Payload payload) {}
    public sealed interface Response permits Committed,Error {}
    public record Committed(FactIntent.Receipt receipt,long revision) implements Response {
        public Committed {
            if(receipt==null||receipt.outcome()!=FactIntent.Outcome.COMMITTED||revision<1||revision>9007199254740991L)
                throw new IllegalArgumentException("Bad committed receipt");
        }
    }
    public enum Code { DENIED,DISABLED,INCOMPATIBLE_API,INVALID_INPUT,CONFLICT,UNKNOWN_OUTCOME,NOT_AVAILABLE }
    public record Error(Code outcome) implements Response {
        public Error {Objects.requireNonNull(outcome);}
    }
    /** Implementation must atomically verify current epoch and scope; enforce idempotency, same-profile
     * explicit meal link, version history and receipt creation. No automatic physical action.
     * Lookup must be owner-scoped and not expose an old epoch as absent.
     */
    public interface Store {
        Response commit(Validated request);
        Response lookup(FactIntent.Key key);
    }
    private final Store store;
    public FactService(Store store){this.store=Objects.requireNonNull(store);}
    private static Error error(Code c){return new Error(c);}
    private static Code authorize(Caller c,Port port,String profile) {
        if(c==null||c.identity()==null||c.registry()==null||c.registry().domain()!=Domain.TEST||
            (c.registry().module()!=AccessPolicy.Module.M02&&c.registry().module()!=AccessPolicy.Module.M03))return Code.DENIED;
        return switch(AccessPolicy.check(c.identity(),c.registry(),new Request(port,Domain.TEST,profile,1))){
            case ALLOW->null; case DENIED->Code.DENIED;case DISABLED->Code.DISABLED;case INCOMPATIBLE_API->Code.INCOMPATIBLE_API;
        };
    }
    private static boolean equal(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null&&a.compareTo(b)==0;}
    private static boolean equal(FactCodec.Nutrients a,FactCodec.Nutrients b){
        return a!=null&&b!=null&&equal(a.carbsG(),b.carbsG())&&equal(a.proteinG(),b.proteinG())&&equal(a.fatG(),b.fatG())&&equal(a.kcal(),b.kcal());
    }
    private static Response verify(Response result,FactIntent.Key key,String digest) {
        if(result instanceof Error)return result;
        if(result instanceof Committed c && c.receipt().key().equals(key) &&
            (digest==null||digest.equals(c.receipt().digest())))return result;
        return error(Code.UNKNOWN_OUTCOME);
    }
    public Response submit(Caller caller,Submit req) {
        if(req==null)return error(Code.INVALID_INPUT);
        boolean meal=req.payload() instanceof MealInput;
        Port port=meal?Port.SUBMIT_MEAL_FACT:Port.SUBMIT_INJECTION_FACT;
        Code denial=authorize(caller,port,req.profile());
        if(denial!=null)return error(denial);
        Validated v;
        try{
            var key=new FactIntent.Key(req.profile(),caller.registry().module().name(),req.requestId(),req.epoch());
            String draft;
            FactIntent.Kind kind;
            if(req.payload() instanceof MealInput m){
                if(m.meal()==null||!equal(m.meal().totals(),m.declaredTotals()))return error(Code.INVALID_INPUT);
                draft=FactCodec.mealDigest(m.meal(),req.occurred());kind=FactIntent.Kind.MEAL;
            }else if(req.payload() instanceof InjectionInput i){
                draft=FactCodec.injectionDigest(i.injection(),req.occurred());kind=FactIntent.Kind.INJECTION;
            }else return error(Code.INVALID_INPUT);
            String digest=FactCodec.confirmedDigest(key,kind,draft,req.occurred(),req.confirmed());
            v=new Validated(key,kind,digest,req.occurred(),req.confirmed(),req.payload());
        }catch(RuntimeException e){return error(Code.INVALID_INPUT);}
        try{return verify(store.commit(v),v.key(),v.digest());}
        catch(RuntimeException e){return error(Code.UNKNOWN_OUTCOME);}
    }
    public Response lookup(Caller caller,Lookup req) {
        if(req==null)return error(Code.INVALID_INPUT);
        Code denial=authorize(caller,Port.LOOKUP_RECEIPT,req.profile());
        if(denial!=null)return error(denial);
        FactIntent.Key key;
        try{key=new FactIntent.Key(req.profile(),caller.registry().module().name(),req.requestId(),req.epoch());}
        catch(RuntimeException e){return error(Code.INVALID_INPUT);}
        try{return verify(store.lookup(key),key,null);}
        catch(RuntimeException e){return error(Code.UNKNOWN_OUTCOME);}
    }
}
