package org.glukopapa.v4.lite.research.cobnumeric;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import static org.glukopapa.v4.lite.research.cobnumeric.FixtureCob.*;

/** End-to-end test of the numerical fixture boundary on independently integrated batch references. */
final class CobBatchReferenceTest {
    private static final Instant AT=Instant.parse("2000-01-01T00:00:00Z");
    private static double max;
    private static int compared;
    private static void compare(double a,double b,int id){
        if(!Double.isFinite(a)||!Double.isFinite(b)||Math.abs(a-b)>1e-6)
            throw new AssertionError("Numerical mismatch in synthetic batch "+id+": "+a+" vs "+b);
        compared++;max=Math.max(max,Math.abs(a-b));
    }
    public static void main(String[] s)throws Exception{
        var cases=new TreeMap<Integer,List<Meal>>();
        int checks=0;
        for(var line:Files.readAllLines(Path.of(s[0]))){
            String[] a=line.split("\t");
            int id=Integer.parseInt(a[0]);
            var meal=new Meal(a[1],a[1]+"-event",1,AT.minusNanos(Math.round(Double.parseDouble(a[3])*60e9)),
                Unit.FIXTURE_GRAMS,Double.parseDouble(a[2]),
                new DurationRange(Double.parseDouble(a[4]),Double.parseDouble(a[5]),Double.parseDouble(a[6]),"fixture-"+a[1]));
            cases.computeIfAbsent(id,k->new ArrayList<>()).add(meal);
        }
        if(cases.size()!=52||cases.values().stream().mapToInt(List::size).max().orElseThrow()!=128)
            throw new AssertionError("Wrong independent inventory bounds");
        for(var line:Files.readAllLines(Path.of(s[1]))){
            var fields=line.split("\t");
            int id=Integer.parseInt(fields[0]);
            var meals=cases.get(id);
            var snapshot=new Snapshot(Scope.FIXTURE,"qa-aggregate-"+id,1,100+id,4,"%064x".formatted(id),AT,AT.plusSeconds(10));
            compare(meals.stream().mapToDouble(Meal::grams).sum(),Double.parseDouble(fields[1]),id);
            int offset=2;
            for(var model:CobCurves.Model.values()){
                var pin=new Evidence(snapshot,true,meals,model);
                var result=assess(pin,new Offered(snapshot,meals),AT);
                if(result.reason()!=Reason.VERIFIED_SYNTHETIC||result.model()!=model||
                    result.unit()!=Unit.FIXTURE_GRAMS||!snapshot.equals(result.snapshot()))
                    throw new AssertionError("Metadata rejected for "+id+": "+result);
                var reordered=meals.stream().sorted(Comparator.comparing(Meal::id).reversed()).toList();
                if(!result.equals(assess(pin,new Offered(snapshot,reordered),AT)))throw new AssertionError("Order-dependent");
                compare(result.remaining().low(),Double.parseDouble(fields[offset++]),id);
                compare(result.remaining().center(),Double.parseDouble(fields[offset++]),id);
                compare(result.remaining().high(),Double.parseDouble(fields[offset++]),id);
                var incomplete=assess(pin,new Offered(snapshot,meals.subList(1,meals.size())),AT);
                if(incomplete.reason()!=Reason.SELECTION_MISMATCH||incomplete.remaining()!=null)
                    throw new AssertionError("Partial aggregate produced a number");
                checks++;
            }
        }
        if(compared!=364||checks!=104)throw new AssertionError("Case count mismatch");
        System.out.printf(java.util.Locale.ROOT,"PASS TC-COB: %d batch/model results, %d independent scalar comparisons, max %.3g fixture g; %d partial-inventory refusals%n",checks,compared,max,checks);
    }
}
