package org.glukopapa.v4.lite.research.cobnumeric;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import static org.glukopapa.v4.lite.research.cobnumeric.FixtureCob.*;

final class FixtureCobTest {
    private static final Instant NOW=Instant.parse("2000-01-01T00:00:00Z");
    private static final Snapshot S=new Snapshot(Scope.FIXTURE,"qa-check",1,4,3,"a".repeat(64),NOW,NOW.plusSeconds(10));
    private static final DurationRange D=new DurationRange(40,65,115,"synthetic-v1");
    private static Meal meal(String id,String event,long version,long seconds,double grams){
        return new Meal(id,event,version,NOW.minusSeconds(seconds),Unit.FIXTURE_GRAMS,grams,D);
    }
    private static void close(double a,double b){if(!Double.isFinite(a)||Math.abs(a-b)>1e-9)throw new AssertionError(a+" != "+b);}
    private static void no(Result r,Reason why){if(r.reason()!=why||r.remaining()!=null||r.unit()!=null)throw new AssertionError(r);}
    private static int vectors(CobCurves.Model model,String path)throws Exception{
        var rows=Files.readAllLines(Path.of(path));
        for(var line:rows.subList(1,rows.size())){
            var s=line.split(","); if(s.length!=4)throw new AssertionError();
            var g=Double.parseDouble(s[0]);var t=Double.parseDouble(s[1]);var e=Double.parseDouble(s[2]);
            close(g*CobCurves.remaining(model,e,t),Double.parseDouble(s[3]));
        }
        return rows.size()-1;
    }
    public static void main(String[] args)throws Exception{
        int count=vectors(CobCurves.Model.GAMMA,"tests/m04-gamma-reference/vectors.csv")
            +vectors(CobCurves.Model.LOOP_STATIC,"tests/m04-loopkit-reference/vectors.csv");
        if(count!=352)throw new AssertionError(count);
        System.out.println("PASS 352 independent numeric COB reference vectors (Gamma and Loop static)");
        var a=meal("a","a1",2,1500,13);var b=meal("b","b1",4,2880,22);
        var rows=List.of(a,b);
        for(var m:CobCurves.Model.values()){
            var pin=new Evidence(S,true,rows,m);
            var batch=assess(pin,new Offered(S,rows),NOW);
            if(batch.reason()!=Reason.VERIFIED_SYNTHETIC||batch.model()!=m||batch.unit()!=Unit.FIXTURE_GRAMS||
               !batch.equals(assess(pin,new Offered(S,List.of(b,a)),NOW)))throw new AssertionError(batch);
            var x=assess(new Evidence(S,true,List.of(a),m),new Offered(S,List.of(a)),NOW).remaining();
            var y=assess(new Evidence(S,true,List.of(b),m),new Offered(S,List.of(b)),NOW).remaining();
            close(batch.remaining().low(),x.low()+y.low()); close(batch.remaining().center(),x.center()+y.center());
            close(batch.remaining().high(),x.high()+y.high());
            if(!(batch.remaining().low()<batch.remaining().high()))throw new AssertionError("Lost modeled range");
            var work=new Snapshot(Scope.WORK,S.id(),S.epoch(),S.revision(),S.settingsRevision(),S.digest(),NOW,S.expires());
            var changed=new Snapshot(S.scope(),S.id(),S.epoch(),S.revision()+1,S.settingsRevision(),S.digest(),NOW,S.expires());
            no(assess(pin,new Offered(work,rows),NOW),Reason.SCOPE);
            no(assess(pin,new Offered(changed,rows),NOW),Reason.SNAPSHOT);
            var otherDigest=new Snapshot(S.scope(),S.id(),S.epoch(),S.revision(),S.settingsRevision(),"b".repeat(64),NOW,S.expires());
            no(assess(pin,new Offered(otherDigest,rows),NOW),Reason.SNAPSHOT);
            no(assess(pin,new Offered(S,rows),S.expires()),Reason.STALE);
            no(assess(new Evidence(S,false,rows,m),new Offered(S,rows),NOW),Reason.INCOMPLETE);
            no(assess(new Evidence(S,true,List.of(),m),new Offered(S,List.of()),NOW),Reason.EMPTY);
            no(assess(pin,new Offered(S,List.of(a,a)),NOW),Reason.INVALID);
            no(assess(pin,new Offered(S,List.of(a,meal("b","a1",4,2880,22))),NOW),Reason.INVALID);
            no(assess(pin,new Offered(S,List.of(a,meal("b","b1",3,2880,22))),NOW),Reason.SELECTION_MISMATCH);
            no(assess(pin,new Offered(S,List.of(a,new Meal(b.id(),b.eventId(),b.version(),b.occurred(),Unit.FIXTURE_ML,b.grams(),D))),NOW),Reason.INVALID);
            no(assess(pin,new Offered(S,List.of(a,new Meal(b.id(),b.eventId(),b.version(),b.occurred(),b.unit(),b.grams(),null))),NOW),Reason.INVALID);
            no(assess(pin,new Offered(S,List.of(a,meal("b","b1",4,-1,22))),NOW),Reason.INVALID);
            var zero=meal("zero","zero1",1,0,0);
            var z=assess(new Evidence(S,true,List.of(zero),m),new Offered(S,List.of(zero)),NOW);
            if(z.reason()!=Reason.VERIFIED_SYNTHETIC)throw new AssertionError(z);close(z.remaining().high(),0);
            var mutable=new ArrayList<>(rows);
            var frozen=new Evidence(S,true,mutable,m);mutable.clear();
            if(!batch.equals(assess(frozen,new Offered(S,rows),NOW)))throw new AssertionError("Pin aliased");
        }
        System.out.println("PASS canonical sums, separate ranges, known zero, immutable inventory and 24 fixture denials (both models)");
    }
}
