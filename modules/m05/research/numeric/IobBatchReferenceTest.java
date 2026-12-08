package org.glukopapa.v4.lite.research.iobnumeric;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.*;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;
import static org.glukopapa.v4.lite.research.iobnumeric.FixtureIob.*;

final class IobBatchReferenceTest {
    private static final Instant AT=Instant.parse("2000-01-01T00:00:00Z");
    private static double max;
    private static void compare(double got,double want){
        if(!Double.isFinite(got)||!Double.isFinite(want)||Math.abs(got-want)>1e-8)
            throw new AssertionError(got+" vs "+want);
        max=Math.max(max,Math.abs(got-want));
    }
    private record BatchRows(Parameters parameters,List<Head> rows){}
    public static void main(String[] args)throws Exception{
        var batches=new TreeMap<Integer,BatchRows>();
        for(var line:Files.readAllLines(Path.of(args[0]))){
            String[] a=line.split("\t");
            int id=Integer.parseInt(a[0]),window=Integer.parseInt(a[1]);
            double peak=Double.parseDouble(a[2]);
            var p=new Parameters("qv-"+id,window,peak);
            var rows=batches.computeIfAbsent(id,k->new BatchRows(p,new ArrayList<>()));
            if(!rows.parameters().equals(p))throw new AssertionError("Fixture changed");
            boolean basal=a[4].equals("BASAL"),voided=a[4].equals("VOIDED");
            var happened=AT.minusNanos(Math.round(Double.parseDouble(a[5])*60e9));
            rows.rows().add(new Head("entry-"+a[3],1,4,happened,happened,
                basal?Kind.BASAL:Kind.RAPID,voided?State.VOIDED:State.CONFIRMED,
                voided?null:MODEL,voided?null:UNIT,voided?null:new BigDecimal(a[6]).stripTrailingZeros().setScale(5)));
        }
        if(batches.size()!=48||batches.values().stream().mapToInt(b->b.rows().size()).max().orElseThrow()!=68)
            throw new AssertionError("Wrong fixture coverage");
        int checked=0,denied=0;
        for(var line:Files.readAllLines(Path.of(args[1]))){
            var a=line.split("\t");int id=Integer.parseInt(a[0]);
            var b=batches.get(id);var p=b.parameters();
            var stamp=new Stamp(Scope.SYNTHETIC,"qa-batch-"+id,1,20+id,7,AT.minusSeconds(p.window()*60+60),AT);
            var cut=new Cut(stamp,"%064x".formatted(id),MODEL,p.version(),AT.plusSeconds(10));
            var pin=new Pin(new Pinned(cut,true,b.rows()),p);
            var r=estimate(pin,new Offered(cut,true,b.rows()),AT);
            if(r.status()!=FixtureIob.Status.ESTIMATE||r.basal()!=BasalDisposition.EXCLUDED_FROM_RAPID||
               !UNIT.equals(r.unit())||!r.cut().equals(cut))throw new AssertionError(r);
            compare(r.remaining(),Double.parseDouble(a[1]));
            compare(r.activity(),Double.parseDouble(a[2]));
            var reverse=b.rows().stream().sorted(Comparator.comparing(Head::id).reversed()).toList();
            if(!r.equals(estimate(pin,new Offered(cut,true,reverse),AT)))throw new AssertionError("Order changed result");
            for(var offer:List.of(new Offered(cut,false,b.rows()),new Offered(cut,true,b.rows().subList(0,b.rows().size()-1)))){
                var no=estimate(pin,offer,AT);
                if(no.status()!=FixtureIob.Status.UNKNOWN||no.remaining()!=null||no.activity()!=null)
                    throw new AssertionError("Partial result must be absent");
                denied++;
            }
            checked++;
        }
        if(checked!=48||denied!=96)throw new AssertionError("Incorrect acceptance denominator");
        System.out.printf(java.util.Locale.ROOT,"PASS TC-IOB: 48 batch results, 96 independent comparisons, max %.3g, 96 partial-history refusals%n",max);
    }
}
