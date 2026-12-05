package org.glukopapa.v4.lite.g0.core;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;

/** TEST-only, private CORE input inventory. Not a model or proof of coverage. */
final class ModelInputFixture {
    enum Reason{HISTORY_NOT_PROVEN,SETTINGS_NOT_PROVEN,MODEL_NOT_PROVEN,UNKNOWN_NUTRIENT}
    record Entry(String factId,long version,long revision,Instant occurred,String payloadDigest){}
    record Input(ResultStamp.Model model,String profile,long epoch,long revision,long settingsVersion,
                 Instant start,Instant end,List<Entry> available,List<Reason> reasons,ResultStamp.Status status){}
    static Input read(TypedFixtureStore store,ResultStamp.Model model,String profile,long epoch,Instant start,Instant end,Instant now){
        Objects.requireNonNull(model);Objects.requireNonNull(start);Objects.requireNonNull(end);Objects.requireNonNull(now);
        if(model==ResultStamp.Model.CALC||!start.isBefore(end)||end.isAfter(now))
            throw new IllegalArgumentException("Unsupported input scope or period");
        var db=store.getReadableDatabase();db.beginTransaction();
        try{
            var current=CorrectionFixtureStore.readCurrent(db,profile,epoch);
            var settings=SettingsFixtureStore.read(db,profile,epoch);
            if(current.revision()!=settings.revision()||current.epoch()!=settings.epoch())throw new IllegalStateException("Inconsistent snapshot");
            long version=settings.effective()==null?0:settings.effective().version();
            var reasons=new ArrayList<Reason>(List.of(Reason.HISTORY_NOT_PROVEN,Reason.MODEL_NOT_PROVEN));
            if(version==0)reasons.add(Reason.SETTINGS_NOT_PROVEN);
            var rows=new ArrayList<Entry>();
            boolean missing=false;
            for(var fact:current.facts()){
                if(fact.state()!=State.CONFIRMED||fact.occurred().isBefore(start)||!fact.occurred().isBefore(end))continue;
                String digest;
                if(model==ResultStamp.Model.COB&&fact.kind()==Kind.MEAL&&fact.payload() instanceof Meal m){
                    if(m.payload().totals().carbsG()==null)missing=true;
                    digest=FactCodec.mealDigest(m.payload(),fact.occurred());
                }else if(model==ResultStamp.Model.IOB&&fact.kind()==Kind.INJECTION&&fact.payload() instanceof Injection i){
                    if(i.payload().insulinClass()!=FactCodec.InsulinClass.RAPID)continue;
                    digest=FactCodec.injectionDigest(i.payload(),fact.occurred());
                }else continue;
                rows.add(new Entry(fact.id(),fact.version(),fact.revision(),fact.occurred(),digest));
            }
            if(missing)reasons.add(Reason.UNKNOWN_NUTRIENT);
            rows.sort(Comparator.comparing(Entry::occurred).thenComparing(Entry::factId));
            var input=new Input(model,profile,epoch,current.revision(),version,start,end,List.copyOf(rows),List.copyOf(reasons),ResultStamp.Status.UNKNOWN);
            db.setTransactionSuccessful();return input;
        }finally{db.endTransaction();}
    }
}
