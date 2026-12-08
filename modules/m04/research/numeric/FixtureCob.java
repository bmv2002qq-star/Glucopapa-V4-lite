package org.glukopapa.v4.lite.research.cobnumeric;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Fixture-only public-source COB implementation. No provider, app, persistence or recommendation. */
final class FixtureCob {
    private FixtureCob(){}
    enum Scope { FIXTURE, WORK }
    enum Reason { VERIFIED_SYNTHETIC, SCOPE, SNAPSHOT, STALE, INCOMPLETE, EMPTY, INVALID, SELECTION_MISMATCH }
    enum Unit { FIXTURE_GRAMS, FIXTURE_ML }
    record Snapshot(Scope scope,String id,long epoch,long revision,long settingsRevision,String digest,Instant at,Instant expires) {}
    record DurationRange(double low,double center,double high,String version) {}
    record Meal(String id,String eventId,long version,Instant occurred,Unit unit,double grams,DurationRange timing) {}
    record Evidence(Snapshot snapshot,boolean covered,List<Meal> inventory,CobCurves.Model model) {
        Evidence {
            inventory=inventory==null||inventory.size()>128?null:java.util.Collections.unmodifiableList(new java.util.ArrayList<>(inventory));
        }
    }
    record Offered(Snapshot snapshot,List<Meal> inventory) {
        Offered {
            inventory=inventory==null||inventory.size()>128?null:java.util.Collections.unmodifiableList(new java.util.ArrayList<>(inventory));
        }
    }
    record Band(double low,double center,double high) {}
    record Result(Reason reason,Snapshot snapshot,CobCurves.Model model,Unit unit,Band remaining) {
        static Result refuse(Reason reason){return new Result(reason,null,null,null,null);}
    }
    static Result assess(Evidence pin,Offered input,Instant now){
        if(pin==null||input==null||pin.snapshot()==null||input.snapshot()==null)
            return Result.refuse(Reason.SNAPSHOT);
        var snap=pin.snapshot();
        if(snap.scope()!=Scope.FIXTURE||input.snapshot().scope()!=Scope.FIXTURE)
            return Result.refuse(Reason.SCOPE);
        if(!snap.equals(input.snapshot())||!id(snap.id())||!snap.id().startsWith("qa-")||
           snap.epoch()<0||snap.revision()<1||snap.settingsRevision()<1||snap.digest()==null||!snap.digest().matches("[0-9a-f]{64}"))
            return Result.refuse(Reason.SNAPSHOT);
        if(now==null||snap.at()==null||snap.expires()==null||now.isBefore(snap.at())||!now.isBefore(snap.expires()))
            return Result.refuse(Reason.STALE);
        if(!pin.covered())return Result.refuse(Reason.INCOMPLETE);
        if(pin.model()==null||pin.inventory()==null||input.inventory()==null)return Result.refuse(Reason.INVALID);
        var canonical=index(pin.inventory(),snap.at());
        var supplied=index(input.inventory(),snap.at());
        if(canonical==null||supplied==null)return Result.refuse(Reason.INVALID);
        if(!canonical.equals(supplied))return Result.refuse(Reason.SELECTION_MISMATCH);
        if(canonical.isEmpty())return Result.refuse(Reason.EMPTY);
        double[] bounds={0,0,0}; double grams=0;
        for(var m:canonical.values()){
            var age=Duration.between(m.occurred(),snap.at());
            double minutes=age.getSeconds()/60.0+age.getNano()/60_000_000_000.0;
            var t=m.timing();
            double[] durations={t.low(),t.center(),t.high()};
            for(int i=0;i<3;i++)bounds[i]+=m.grams()*CobCurves.remaining(pin.model(),minutes,durations[i]);
            grams+=m.grams();
        }
        double a=bounds[0], b=bounds[1], c=bounds[2];
        if(!Double.isFinite(a)||!Double.isFinite(b)||!Double.isFinite(c)||a<0||a>b||b>c||c>grams)
            return Result.refuse(Reason.INVALID);
        return new Result(Reason.VERIFIED_SYNTHETIC,snap,pin.model(),Unit.FIXTURE_GRAMS,new Band(a,b,c));
    }
    private static boolean id(String s){return s!=null&&s.matches("[A-Za-z0-9._-]{1,80}");}
    private static boolean duration(double n){return Double.isFinite(n)&&n>=1&&n<=1440;}
    private static Map<String,Meal> index(List<Meal> rows,Instant at){
        var events=new HashSet<String>();
        var m=new TreeMap<String,Meal>();
        for(var r:rows){
            if(r==null||!id(r.id())||!id(r.eventId())||r.version()<1||r.occurred()==null||r.occurred().isAfter(at)
               ||r.unit()!=Unit.FIXTURE_GRAMS||!Double.isFinite(r.grams())||r.grams()<0||r.grams()>1_000_000||
               r.timing()==null)return null;
            var t=r.timing();
            if(!id(t.version())||!duration(t.low())||!duration(t.center())||!duration(t.high())||
               t.low()>t.center()||t.center()>t.high()||!events.add(r.eventId())||m.putIfAbsent(r.id(),r)!=null)
                return null;
        }
        return m;
    }
}
