package org.glukopapa.v4.lite.research.join;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.core.FactService.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Domain;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import org.glukopapa.v4.lite.security.AccessPolicy.Identity;
import org.glukopapa.v4.lite.security.AccessPolicy.Port;
import org.glukopapa.v4.lite.security.AccessPolicy.Registry;
import org.glukopapa.v4.lite.research.cobnumeric.CobProducer;
import org.glukopapa.v4.lite.research.iobnumeric.IobProducer;
import static org.glukopapa.v4.lite.research.join.JoinTypes.*;

final class CoreFactToModelTest {
    private static final String ID="qa-core-ledger";
    private static final Instant T=Instant.parse("2000-01-01T00:00:00Z");
    private static final String CERT="a".repeat(64);
    private record Fact(Validated accepted,Committed commit){}

    /** In-memory test store behind CORE FactService; no IPC or Android persistence. */
    private static final class FixtureStore implements Store {
        private final LinkedHashMap<FactIntent.Key,Fact> facts=new LinkedHashMap<>();
        @Override public synchronized Response commit(Validated v){
            if(!ID.equals(v.key().profile())||v.key().epoch()!=1)return new FactService.Error(Code.DENIED);
            var prior=facts.get(v.key());
            if(prior!=null)return prior.accepted().digest().equals(v.digest())?prior.commit():new FactService.Error(Code.CONFLICT);
            if(v.payload() instanceof InjectionInput i && i.injection().mealFactId()!=null&&facts.values().stream()
                    .noneMatch(x->x.accepted().kind()==FactIntent.Kind.MEAL&&
                        x.commit().receipt().factId().equals(i.injection().mealFactId())))
                return new FactService.Error(Code.INVALID_INPUT);
            long revision=facts.size()+1;
            var receipt=new FactIntent.Receipt(v.key(),v.digest(),FactIntent.Outcome.COMMITTED,"qa-fact-"+revision,1L);
            var created=new Committed(receipt,revision);facts.put(v.key(),new Fact(v,created));return created;
        }
        @Override public synchronized Response lookup(FactIntent.Key key){
            var found=facts.get(key);return found==null?new FactService.Error(Code.NOT_AVAILABLE):found.commit();
        }
        synchronized ModelRows take(boolean covered)throws Exception{
            var meals=new ArrayList<MealRow>();
            var shots=new ArrayList<ShotRow>();
            var stamp=new StringBuilder(ID).append("|1|").append(facts.size()).append("|7|").append(T).append("|").append(covered);
            for(var f:facts.values()){
                var a=f.accepted();var r=f.commit().receipt();
                stamp.append('|').append(f.commit().revision()).append(':').append(r.digest());
                if(a.payload() instanceof MealInput meal){
                    var n=meal.meal().totals().carbsG();
                    meals.add(new MealRow(r.factId(),r.version(),a.occurred(),n==null?null:n.doubleValue()));
                }else if(a.payload() instanceof InjectionInput shot){
                    var i=shot.injection();
                    shots.add(new ShotRow(r.factId(),r.version(),f.commit().revision(),a.occurred(),a.confirmed(),
                         i.insulinClass()==FactCodec.InsulinClass.BASAL,i.recordedUnits()));
                }
            }
            String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(stamp.toString().getBytes(StandardCharsets.UTF_8)));
            return new ModelRows(new Cut("FIXTURE",ID,1,facts.size(),7,digest,T,T.plusSeconds(10)),covered,meals,shots);
        }
    }
    private static Caller caller(Module m,Domain domain){
        String pkg="org.glukopapa.fixture."+m.name().toLowerCase(java.util.Locale.ROOT);
        return new Caller(new Identity(1000,pkg,CERT,domain),
            new Registry(m,pkg,CERT,domain,1,1,true,ID,EnumSet.allOf(Port.class)));
    }
    private static Submit meal(String id,BigDecimal carbs){
        var meal=new FactCodec.Meal(List.of(new FactCodec.MealLine("qa-row","fixture-food","invented","v1",FactCodec.Unit.G,
            BigDecimal.TEN,new FactCodec.Nutrients(carbs,null,null,null))),null);
        var t=T.minusSeconds(23);
        return new Submit(id,ID,1,t,t,new MealInput(meal,meal.totals()));
    }
    private static Submit shot(String id,FactCodec.InsulinClass cls,String link){
        var t=T.minusSeconds(125);
        return new Submit(id,ID,1,t,t,new InjectionInput(new FactCodec.Injection("fixture-drug",cls,
            new BigDecimal("0.75"),link)));
    }
    private static void check(boolean ok){if(!ok)throw new AssertionError("Core-to-model invariant");}
    private static List<Signal> compare(ModelRows data){
        var cob=CobProducer.runCore(data,true,T);var iob=IobProducer.runCore(data,T);
        check(cob!=null&&iob!=null&&data.cut().equals(cob.cut())&&data.cut().equals(iob.cut()));
        check(JoinedFixtureTest.gate(data.cut(),true,JoinedFixtureTest.base(data.cut()),cob,iob,T)
            .equals("SYNTHETIC_INPUTS_MATCH_NO_CALCULATION"));
        return List.of(cob,iob);
    }
    public static void main(String[] args)throws Exception{
        var store=new FixtureStore();var core=new FactService(store);
        var food=meal("qa-request-food",BigDecimal.valueOf(9));
        check(core.submit(caller(Module.M02,Domain.WORK),food).equals(new FactService.Error(Code.DENIED)));
        var m=(Committed)core.submit(caller(Module.M02,Domain.TEST),food);
        var onlyMeal=store.take(true);var pair1=compare(onlyMeal);
        check(pair1.get(0).center()>0&&pair1.get(1).center()==0);
        var inject=shot("qa-request-injection",FactCodec.InsulinClass.RAPID,m.receipt().factId());
        var i=(Committed)core.submit(caller(Module.M03,Domain.TEST),inject);
        var both=store.take(true);var pair2=compare(both);
        check(both.cut().revision()==2&&!onlyMeal.cut().digest().equals(both.cut().digest()));
        check(pair1.get(0).center().equals(pair2.get(0).center())&&pair2.get(1).center()>0);
        check(JoinedFixtureTest.gate(both.cut(),true,JoinedFixtureTest.base(both.cut()),pair1.get(0),pair2.get(1),T).equals("CUT"));
        check(core.submit(caller(Module.M03,Domain.TEST),inject).equals(i)&&store.take(true).equals(both));
        check(core.submit(caller(Module.M03,Domain.TEST),shot("bad-link",FactCodec.InsulinClass.RAPID,"missing"))
            .equals(new FactService.Error(Code.INVALID_INPUT))&&store.take(true).equals(both));
        core.submit(caller(Module.M03,Domain.TEST),shot("qa-basal",FactCodec.InsulinClass.BASAL,null));
        var withBasal=compare(store.take(true));
        check(withBasal.get(1).center().equals(pair2.get(1).center()));
        var incomplete=store.take(false);
        check(CobProducer.runCore(incomplete,true,T)==null&&IobProducer.runCore(incomplete,T)==null);
        core.submit(caller(Module.M02,Domain.TEST),meal("qa-unknown-food",null));
        var unknown=store.take(true);
        check(CobProducer.runCore(unknown,true,T)==null&&IobProducer.runCore(unknown,T)!=null);
        System.out.println("PASS actual CORE FactService TEST receipts to both numerical models: shared digest/revisions, dedup, old/new rejection, basal ignored and UNKNOWN for incomplete input");
    }
}
