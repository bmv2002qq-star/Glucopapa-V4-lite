package org.glukopapa.v4.lite.g0.core;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;

/** TEST-only, private CORE input inventory. Not a model or proof of coverage. */
final class ModelInputFixture {
    enum Reason{HISTORY_NOT_PROVEN,SETTINGS_NOT_PROVEN,MODEL_NOT_PROVEN,UNKNOWN_NUTRIENT,SETTINGS_ABSENT,FUTURE_CONFIRMED_HEAD}
    record Entry(String factId,long version,long revision,Instant occurred,String payloadDigest){}
    record Input(ResultStamp.Model model,String profile,long epoch,long revision,long settingsVersion,
                 Instant start,Instant end,List<Entry> available,List<Reason> reasons,ResultStamp.Status status){}
    record FixtureRow(String id,long version,long revision,Instant occurred,Instant confirmed,String quantity,String unit){}
    record Packet(Input metadata,List<FixtureRow> rows){}
    static Input read(TypedFixtureStore store,ResultStamp.Model model,String profile,long epoch,Instant start,Instant end,Instant now){
        return collect(store,model,profile,epoch,start,end,now,false).metadata();
    }
    static Packet fixtureRows(TypedFixtureStore store,ResultStamp.Model model,String profile,long epoch,Instant start,Instant end,Instant now){
        return collect(store,model,profile,epoch,start,end,now,true);
    }
    private static Packet collect(TypedFixtureStore store,ResultStamp.Model model,String profile,long epoch,
                                  Instant start,Instant end,Instant now,boolean fixtureRows){
        Objects.requireNonNull(model);Objects.requireNonNull(start);Objects.requireNonNull(end);Objects.requireNonNull(now);
        if(model==ResultStamp.Model.CALC||!start.isBefore(end)||end.isAfter(now))
            throw new IllegalArgumentException("Unsupported input scope or period");
        var db=store.getReadableDatabase();db.beginTransaction();
        try{
            var current=CorrectionFixtureStore.readCurrent(db,profile,epoch);
            var settings=SettingsFixtureStore.read(db,profile,epoch);
            if(current.revision()!=settings.revision()||current.epoch()!=settings.epoch())throw new IllegalStateException("Inconsistent snapshot");
            long version=settings.effective()==null?0:settings.effective().version();
            var reasons=new ArrayList<Reason>(List.of(Reason.HISTORY_NOT_PROVEN,Reason.MODEL_NOT_PROVEN,Reason.SETTINGS_NOT_PROVEN));
            if(version==0)reasons.add(Reason.SETTINGS_ABSENT);
            // This is a current-head inventory, not reconstruction of historical as-of state.
            // A clock rollback or future confirmation invalidates the current head for the query.
            boolean future=settings.effective()!=null&&settings.effective().confirmedAt().isAfter(now);
            var rows=new ArrayList<Entry>();
            var payload=new ArrayList<FixtureRow>();
            boolean missing=false;
            for(var fact:current.facts()){
                if(fact.confirmed().isAfter(now)){
                    future=true;
                    continue;
                }
                if(fact.state()!=State.CONFIRMED||fact.occurred().isBefore(start)||!fact.occurred().isBefore(end))continue;
                String digest;
                java.math.BigDecimal amount=null;String unit=null;
                if(model==ResultStamp.Model.COB&&fact.kind()==Kind.MEAL&&fact.payload() instanceof Meal m){
                    amount=m.payload().totals().carbsG();unit="fixture-g";
                    if(amount==null)missing=true;
                    digest=FactCodec.mealDigest(m.payload(),fact.occurred());
                }else if(model==ResultStamp.Model.IOB&&fact.kind()==Kind.INJECTION&&fact.payload() instanceof Injection i){
                    if(i.payload().insulinClass()!=FactCodec.InsulinClass.RAPID)continue;
                    amount=i.payload().recordedUnits();unit="fixture-q";
                    digest=FactCodec.injectionDigest(i.payload(),fact.occurred());
                }else continue;
                rows.add(new Entry(fact.id(),fact.version(),fact.revision(),fact.occurred(),digest));
                if(fixtureRows&&amount!=null&&payload.size()<33)
                    payload.add(new FixtureRow(fact.id(),fact.version(),fact.revision(),fact.occurred(),fact.confirmed(),
                        amount.stripTrailingZeros().toPlainString(),unit));
            }
            if(missing)reasons.add(Reason.UNKNOWN_NUTRIENT);
            if(future){
                reasons.add(Reason.FUTURE_CONFIRMED_HEAD);
                // Do not expose a mixed-time partial inventory as a coherent input set.
                rows.clear();
            }
            rows.sort(Comparator.comparing(Entry::occurred).thenComparing(Entry::factId));
            var input=new Input(model,profile,epoch,current.revision(),version,start,end,List.copyOf(rows),List.copyOf(reasons),ResultStamp.Status.UNKNOWN);
            if(!fixtureRows||missing||future||rows.size()!=payload.size()||payload.size()>32)payload.clear();
            db.setTransactionSuccessful();return new Packet(input,List.copyOf(payload));
        }finally{db.endTransaction();}
    }
}
