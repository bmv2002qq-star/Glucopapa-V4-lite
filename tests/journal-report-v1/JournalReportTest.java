import org.glukopapa.v4.lite.journal.JournalReport;
import org.glukopapa.v4.lite.journal.JournalReport.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
public final class JournalReportTest {
    private static final Instant START=Instant.parse("2026-01-01T00:00:00Z"), END=START.plusSeconds(86400);
    private static final Period WINDOW=new Period(START,END);
    private static final Coverage PARTIAL=new Coverage(false,true,History.NOT_PROVEN);
    private static int count;
    static BigDecimal n(String s) { return new BigDecimal(s); }
    static Fact f(String id,Instant t,State s,Payload p) { return new Fact(id,"synthetic",1,t,s,p); }
    static void check(boolean b,String label) { if(!b) throw new AssertionError(label); count++; }
    static void reject(Runnable r,String label) {
        try { r.run(); } catch(IllegalArgumentException|IllegalStateException e) { count++; return; }
        throw new AssertionError(label);
    }
    static Report report(Fact... facts) { return JournalReport.create("synthetic",WINDOW,PARTIAL,List.of(facts)); }
    public static void main(String[] args) {
        var a=f("a",START,State.CONFIRMED,new Meal(n("1.25")));
        var b=f("b",START,State.CONFIRMED,new Meal(n("2.75")));
        var missing=f("c",START,State.CONFIRMED,new Meal(null));
        var zero=f("d",START,State.CONFIRMED,new Meal(n("0")));
        var voided=f("e",START,State.VOIDED,new Meal(n("999")));
        var end=f("f",END,State.CONFIRMED,new Meal(n("999")));
        var before=f("g",START.minusNanos(1),State.CONFIRMED,new Meal(n("999")));
        var r=report(end,b,a,missing,zero,voided,before);
        check(r.rows().stream().map(Fact::id).toList().equals(List.of("a","b","c","d","e")),"period/order/void retained");
        check(r.carbsG().knownSum().compareTo(n("4.00"))==0 && r.carbsG().knownCount()==3 && r.carbsG().unknownCount()==1,"known subtotal not complete");
        check(!r.coverage().selectionComplete() && r.coverage().history()==History.NOT_PROVEN,"coverage retained");
        check(report(missing).carbsG().knownSum()==null,"unknown not zero");
        check(report(zero).carbsG().knownSum().signum()==0,"confirmed zero");
        check(report().carbsG().knownSum()==null && report().carbsG().knownCount()==0,"empty not inferred zero");
        reject(()->report(a,a),"duplicate");
        reject(()->report(new Fact("x","other",1,START,State.CONFIRMED,new Meal(null))),"foreign");
        reject(()->JournalReport.create("synthetic",WINDOW,new Coverage(true,false,History.UNKNOWN),List.of(a)),"partial transfer");
        reject(()->new Meal(n("-1")),"negative meal");
        var fast=f("rapid",START,State.CONFIRMED,new Injection(InsulinClass.RAPID,n("1")));
        var basal=f("basal",START,State.CONFIRMED,new Injection(InsulinClass.BASAL,n("2")));
        var recorded=report(fast,basal);
        check(recorded.rapidUnits().knownSum().equals(n("1")) && recorded.basalUnits().knownSum().equals(n("2")),"separate recorded totals");
        var cgm=new Cgm(n("7.123"),Quality.VALID,Freshness.STALE);
        check(cgm.displayValue().equals(n("7.123")) && cgm.freshness()==Freshness.STALE,"canonical value unchanged and stale labeled");
        var unknown=new Cgm(n("7"),Quality.UNVERIFIED_SOURCE,Freshness.UNKNOWN);
        check(unknown.displayValue()==null,"unverified value hidden");
        for(Quality q:List.of(Quality.INVALID,Quality.UNKNOWN)) check(new Cgm(null,q,Freshness.UNKNOWN).displayValue()==null,"unknown CGM");
        reject(()->new Cgm(null,Quality.VALID,Freshness.FRESH),"missing canonical valid");
        var cgms=report(f("v",START,State.CONFIRMED,cgm),f("u",START,State.CONFIRMED,unknown));
        check(cgms.validCgmCount()==1 && cgms.uncertainCgmCount()==1,"quality counts");
        ZoneId zone=ZoneId.of("Europe/London");
        var spring=Period.days(LocalDate.of(2026,3,29),LocalDate.of(2026,3,30),zone);
        var autumn=Period.days(LocalDate.of(2026,10,25),LocalDate.of(2026,10,26),zone);
        check(Duration.between(spring.start(),spring.end()).toHours()==23,"spring DST");
        check(Duration.between(autumn.start(),autumn.end()).toHours()==25,"autumn DST");
        reject(()->new Period(END,START),"bad period");
        var many=new ArrayList<Fact>();
        for(int i=0;i<2501;i++) many.add(f("f"+i,START,State.CONFIRMED,new Meal(n("1"))));
        var big=JournalReport.create("synthetic",WINDOW,new Coverage(true,true,History.UNKNOWN),many);
        check(big.rows().size()==2501 && big.carbsG().knownSum().equals(n("2501")),"no 2000 cap");
        System.out.println("PASS JournalReport "+count+"/"+count);
    }
}
