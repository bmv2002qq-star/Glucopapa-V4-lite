import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.core.FactService.*;
import org.glukopapa.v4.lite.contract.*;
import org.glukopapa.v4.lite.security.AccessPolicy.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
public final class FactServiceTest {
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final String SHA="a".repeat(64);
    static int count;
    static BigDecimal n(String s){return new BigDecimal(s);}
    static Caller caller(Module m,Domain d,boolean enabled){
        return new Caller(new Identity(1000,"org.synthetic",SHA,d),
            new Registry(m,"org.synthetic",SHA,d,1,1,enabled,"synthetic",EnumSet.allOf(Port.class)));
    }
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);count++;}
    static void err(Response r,Code c){check(r instanceof FactService.Error e&&e.outcome()==c,"Expected "+c+" got "+r);}
    static final class Fake implements Store {
        int calls;boolean fail,wrong;long epoch;
        Map<FactIntent.Key,Committed> receipts=new HashMap<>();
        public Response commit(Validated v){
            calls++;
            if(fail)throw new IllegalStateException("synthetic failure");
            if(v.key().epoch()!=epoch)return new FactService.Error(Code.UNKNOWN_OUTCOME);
            if(v.payload() instanceof InjectionInput i && i.injection().mealFactId()!=null &&
                receipts.values().stream().noneMatch(c->c.receipt().factId().equals(i.injection().mealFactId())&&
                    c.receipt().key().profile().equals(v.key().profile())&&c.receipt().key().owner().equals("M02")&&c.receipt().key().epoch()==epoch))
                return new FactService.Error(Code.INVALID_INPUT);
            if(wrong)return new Committed(new FactIntent.Receipt(v.key(),"b".repeat(64),FactIntent.Outcome.COMMITTED,"wrong",1L),1);
            Committed prior=receipts.get(v.key());
            if(prior!=null)return prior.receipt().digest().equals(v.digest())?prior:new FactService.Error(Code.CONFLICT);
            var c=new Committed(new FactIntent.Receipt(v.key(),v.digest(),FactIntent.Outcome.COMMITTED,"synthetic-f"+(receipts.size()+1),1L),receipts.size()+1);
            receipts.put(v.key(),c);return c;
        }
        public Response lookup(FactIntent.Key k){
            calls++;
            if(fail)throw new IllegalStateException();
            if(k.epoch()!=epoch)return new FactService.Error(Code.UNKNOWN_OUTCOME);
            return receipts.containsKey(k)?receipts.get(k):new FactService.Error(Code.NOT_AVAILABLE);
        }
    }
    public static void main(String[] args){
        var store=new Fake();var svc=new FactService(store);
        var m02=caller(Module.M02,Domain.TEST,true);var m03=caller(Module.M03,Domain.TEST,true);
        var meal=new FactCodec.Meal(List.of(new FactCodec.MealLine("row","product","source","v1",FactCodec.Unit.G,n("1"),new FactCodec.Nutrients(n("0.1"),null,null,null))),null);
        var req=new Submit("r","synthetic",0,T,T,new MealInput(meal,meal.totals()));
        err(svc.submit(caller(Module.M02,Domain.WORK,true),req),Code.DENIED);
        err(svc.submit(m03,req),Code.DENIED);
        err(svc.submit(caller(Module.M02,Domain.TEST,false),req),Code.DISABLED);
        err(svc.submit(m02,new Submit("r","other",0,T,T,req.payload())),Code.DENIED);
        err(svc.submit(m02,new Submit("r","synthetic",0,T,T.minusNanos(1),req.payload())),Code.INVALID_INPUT);
        err(svc.submit(m02,new Submit("r","synthetic",0,T,T,new MealInput(meal,new FactCodec.Nutrients(n("0"),null,null,null)))),Code.INVALID_INPUT);
        check(store.calls==0,"no rejected request reached store");
        var c=(Committed)svc.submit(m02,req);
        var key=new FactIntent.Key("synthetic","M02","r",0);
        String digest=FactCodec.confirmedDigest(key,FactIntent.Kind.MEAL,FactCodec.mealDigest(meal,T),T,T);
        check(c.receipt().key().equals(key)&&c.receipt().digest().equals(digest),"server recomputation");
        check(svc.submit(m02,req).equals(c)&&store.receipts.size()==1,"same operation");
        err(svc.submit(m02,new Submit("r","synthetic",0,T,T.plusNanos(1),req.payload())),Code.CONFLICT);
        check(svc.lookup(m02,new Lookup("r","synthetic",0)).equals(c),"scoped receipt");
        err(svc.lookup(m03,new Lookup("r","synthetic",0)),Code.NOT_AVAILABLE);
        err(svc.lookup(m02,new Lookup("r","other",0)),Code.DENIED);
        var injection=new FactCodec.Injection("synthetic-med",FactCodec.InsulinClass.RAPID,n("1"),c.receipt().factId());
        var ir=new Submit("i","synthetic",0,T,T,new InjectionInput(injection));
        err(svc.submit(m02,ir),Code.DENIED);
        check(svc.submit(m03,ir) instanceof Committed,"explicit linked record");
        err(svc.submit(m03,new Submit("j","synthetic",0,T,T,new InjectionInput(
            new FactCodec.Injection("synthetic-med",FactCodec.InsulinClass.BASAL,n("1"),"missing")))),Code.INVALID_INPUT);
        store.epoch=1;
        err(svc.lookup(m02,new Lookup("r","synthetic",0)),Code.UNKNOWN_OUTCOME);
        err(svc.submit(m02,req),Code.UNKNOWN_OUTCOME);
        store.fail=true;
        err(svc.lookup(m03,new Lookup("i","synthetic",1)),Code.UNKNOWN_OUTCOME);
        err(svc.submit(m03,new Submit("new","synthetic",1,T,T,new InjectionInput(injection))),Code.UNKNOWN_OUTCOME);
        store.fail=false;store.epoch=0;store.wrong=true;
        err(svc.submit(m02,req),Code.UNKNOWN_OUTCOME);
        System.out.println("PASS FactService "+count+"/"+count);
    }
}
