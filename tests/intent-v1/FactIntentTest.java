import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.contract.FactIntent.*;
import org.glukopapa.v4.lite.injection.InjectionRecord;
import org.glukopapa.v4.lite.injection.InjectionRecord.*;
import java.math.BigDecimal;
import java.time.Instant;
public final class FactIntentTest {
    static int count;
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final Key KEY=new Key("synthetic","M03","request",0);
    static final String DIGEST="a".repeat(64);
    static void check(boolean v,String name){if(!v)throw new AssertionError(name);count++;}
    static void reject(Runnable r,String name){
        try{r.run();}catch(IllegalArgumentException|IllegalStateException|NullPointerException e){count++;return;}
        throw new AssertionError(name);
    }
    static Intent draft(){return FactIntent.draft(KEY,Kind.INJECTION,DIGEST,T);}
    public static void main(String[] args){
        Intent d=draft();
        reject(()->FactIntent.beginSubmission(d,0),"unconfirmed");
        check(FactIntent.cancelDraft(d).phase()==Phase.CANCELLED,"cancel draft");
        reject(()->FactIntent.confirmExistingFact(d,T.minusSeconds(1)),"invalid confirmation time");
        Intent confirmed=FactIntent.confirmExistingFact(d,T);
        check(confirmed.phase()==Phase.CONFIRMED && confirmed.key().equals(KEY),"stable confirmed ID");
        reject(()->FactIntent.cancelDraft(confirmed),"no cancel existing fact");
        check(FactIntent.recover(confirmed).phase()==Phase.UNKNOWN_OUTCOME,"conservative recovery");
        check(!confirmed.digest().equals(DIGEST),"confirmation bound");
        Intent started=FactIntent.beginSubmission(confirmed,0);
        check(FactIntent.receiptLookupOnly(started),"pending lookup only");
        reject(()->FactIntent.beginSubmission(started,0),"no duplicate submit");
        check(FactIntent.beginSubmission(confirmed,1).phase()==Phase.UNKNOWN_OUTCOME,"epoch changed");
        Intent unknown=FactIntent.recover(started);
        check(unknown.phase()==Phase.UNKNOWN_OUTCOME && unknown.digest().equals(confirmed.digest()),"recover same identity");
        reject(()->FactIntent.beginSubmission(unknown,0),"no repeat on unknown");
        for(Outcome outcome:new Outcome[]{Outcome.DENIED,Outcome.CONFLICT,Outcome.NOT_AVAILABLE,Outcome.UNKNOWN_OUTCOME}){
            check(FactIntent.resolve(unknown,new Receipt(KEY,confirmed.digest(),outcome,null,null),0).phase()==Phase.UNKNOWN_OUTCOME,"not committed");
        }
        Receipt ok=new Receipt(KEY,confirmed.digest(),Outcome.COMMITTED,"f",1L);
        check(FactIntent.resolve(unknown,null,0).phase()==Phase.UNKNOWN_OUTCOME,"absent receipt");
        check(FactIntent.resolve(unknown,ok,1).phase()==Phase.UNKNOWN_OUTCOME,"old receipt epoch");
        check(FactIntent.resolve(unknown,new Receipt(new Key("other","M03","request",0),confirmed.digest(),Outcome.COMMITTED,"f",1L),0).phase()==Phase.UNKNOWN_OUTCOME,"other profile");
        check(FactIntent.resolve(unknown,new Receipt(KEY,"b".repeat(64),Outcome.COMMITTED,"f",1L),0).phase()==Phase.UNKNOWN_OUTCOME,"other digest");
        Intent done=FactIntent.resolve(unknown,ok,0);
        check(done.phase()==Phase.RECORDED && done.recordedFactId().equals("f") && done.recordVersion()==1,"receipt recorded");
        check(FactIntent.recover(done).equals(done),"terminal recovery");
        reject(()->FactIntent.beginSubmission(done,0),"terminal not resubmitted");
        reject(()->FactIntent.draft(new Key("synthetic","M02","r",0),Kind.INJECTION,DIGEST,T),"wrong owner");
        var a=new Reported("synthetic-med",InsulinClass.RAPID,new BigDecimal("1.00"),T,null);
        var b=new Reported("synthetic-med",InsulinClass.RAPID,new BigDecimal("1"),T,null);
        check(InjectionRecord.digest(a).equals(InjectionRecord.digest(b)),"canonical decimal");
        check(!InjectionRecord.digest(a).equals(InjectionRecord.digest(new Reported("synthetic-med",InsulinClass.BASAL,new BigDecimal("1"),T,null))),"class distinct");
        check(!InjectionRecord.digest(a).equals(InjectionRecord.digest(new Reported("synthetic-med",InsulinClass.RAPID,new BigDecimal("1"),T,"explicit-meal"))),"explicit link");
        check(InjectionRecord.draft(KEY,a).phase()==Phase.DRAFT,"reported only");
        reject(()->new Reported("synthetic-med",InsulinClass.RAPID,new BigDecimal("-1"),T,null),"negative record");
        reject(()->new Reported("synthetic-med",InsulinClass.RAPID,new BigDecimal("0"),T,null),"zero record");
        reject(()->new Reported("synthetic-med",null,new BigDecimal("1"),T,null),"class required");
        System.out.println("PASS FactIntent "+count+"/"+count);
    }
}
