package org.glukopapa.v4.lite.working;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactCodec;

/** In-process journal projection. Caller must independently authorize the active profile.
 * Continuations are local objects; do not serialize them as public IPC tokens.
 */
final class WorkingJournalReader {
    private static final DateTimeFormatter ORDER = new DateTimeFormatterBuilder().appendInstant(9).toFormatter();
    private static final Duration MAX_PERIOD = Duration.ofDays(93);
    enum Status { OK, ABSENT, STALE_EPOCH, STALE_SNAPSHOT, WRONG_CONTINUATION, DAMAGED_RECORD }
    record ReadScope(String profile, long epoch) {
        ReadScope { new CoreFactLedger.Scope(profile, "M02", epoch, "scope-check"); }
    }
    enum JournalKind {
        ALL, MEAL, INJECTION;
        boolean includes(WorkingFactPayload.Payload payload) {
            return this == ALL || (this == MEAL && payload instanceof WorkingFactPayload.MealFact)
                || (this == INJECTION && payload instanceof WorkingFactPayload.InjectionFact);
        }
    }
    record Query(Instant fromInclusive, Instant toExclusive, int limit, JournalKind kind) {
        Query(Instant fromInclusive, Instant toExclusive, int limit) {
            this(fromInclusive,toExclusive,limit,JournalKind.ALL);
        }
        Query {
            if (kind == null || fromInclusive == null || toExclusive == null || !fromInclusive.isBefore(toExclusive) ||
                Duration.between(fromInclusive, toExclusive).compareTo(MAX_PERIOD) > 0 || limit < 1 || limit > 50)
                throw new IllegalArgumentException("Invalid bounded journal query");
            order(fromInclusive);
            order(toExclusive);
        }
    }
    record Fact(String id, long revision, Instant occurred, Instant confirmed,
                WorkingFactPayload.Payload payload, boolean amended) {
        Fact(String id,long revision,Instant occurred,Instant confirmed,WorkingFactPayload.Payload payload) {
            this(id,revision,occurred,confirmed,payload,false);
        }
    }
    enum EffectiveStatus { VISIBLE, VOIDED, DAMAGED }
    record Effective(EffectiveStatus status, WorkingFactPayload.Payload payload, boolean amended) {
        Effective(EffectiveStatus status,WorkingFactPayload.Payload payload) { this(status,payload,false); }
        Effective {
            Objects.requireNonNull(status);
            if ((status == EffectiveStatus.VISIBLE) != (payload != null) || (amended && payload == null))
                throw new IllegalArgumentException("Invalid projection result");
        }
    }
    interface ProjectedSnapshot {
        long correctionSequence();
        Effective apply(Fact original);
    }
    /** Open once in the reader's transaction, after the persisted profile head was matched. */
    interface Projection {
        ProjectedSnapshot open(SQLiteDatabase db, ReadScope scope, long factRevision);
    }
    private static final ProjectedSnapshot IDENTITY = new ProjectedSnapshot() {
        @Override public long correctionSequence() { return 0; }
        @Override public Effective apply(Fact original) { return new Effective(EffectiveStatus.VISIBLE, original.payload()); }
    };
    private record Pinned(ProjectedSnapshot snapshot,long sequence) {}

    record Page(Status status, long revision, long correctionSequence, List<Fact> facts, Continuation next) {
        Page(Status status,long revision,List<Fact> facts,Continuation next) { this(status,revision,0,facts,next); }
        Page { facts = List.copyOf(facts); }
        private static Page denied(Status status) { return new Page(status, 0, List.of(), null); }
    }
    static final class Continuation {
        private final ReadScope scope;
        private final Query query;
        private final long revision, correctionSequence;
        private final String when, id;
        private Continuation(ReadScope scope, Query query, long revision, long correctionSequence, String when, String id) {
            this.scope = scope; this.query = query; this.revision = revision;
            this.correctionSequence = correctionSequence; this.when = when; this.id = id;
        }
    }
    private final CoreFactLedger ledger;
    private final Projection projection;
    WorkingJournalReader(CoreFactLedger ledger) { this(ledger,(db,scope,revision)->IDENTITY); }
    WorkingJournalReader(CoreFactLedger ledger,Projection projection) {
        this.ledger = Objects.requireNonNull(ledger);
        this.projection = Objects.requireNonNull(projection);
    }
    private Pinned pin(SQLiteDatabase db, ReadScope scope,long revision) {
        var opened=projection.open(db,scope,revision);
        if(opened==null)throw new IllegalArgumentException("Projection unavailable");
        long sequence=opened.correctionSequence();
        if(sequence<0 || sequence>CoreFactLedger.MAX_SAFE)throw new IllegalArgumentException("Invalid correction sequence");
        return new Pinned(opened,sequence);
    }
    private static Fact effective(Pinned pin, Fact original) {
        var projected=pin.snapshot().apply(original);
        if(projected==null || projected.status()==EffectiveStatus.DAMAGED)
            throw new IllegalArgumentException("Damaged projection");
        if(projected.status()==EffectiveStatus.VOIDED)return null;
        var payload=projected.payload();
        if(!(original.payload() instanceof WorkingFactPayload.MealFact && payload instanceof WorkingFactPayload.MealFact)
            && !(original.payload() instanceof WorkingFactPayload.InjectionFact a
                && payload instanceof WorkingFactPayload.InjectionFact b
                && Objects.equals(a.injection().mealFactId(),b.injection().mealFactId())))
            throw new IllegalArgumentException("Changed projected fact identity");
        return new Fact(original.id(),original.revision(),original.occurred(),original.confirmed(),payload,projected.amended());
    }

    /** Revalidate a cached owner detail without reading or rendering a stale fact. */
    /** One owner-local projection head, with no row reads or writes. */
    record ChangeHead(long revision,long correctionSequence) {}
    ChangeHead changeHead(ReadScope scope) {
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            long revision;
            try(var row=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!row.moveToFirst() || row.getLong(0)!=scope.epoch())return null;
                revision=row.getLong(1);
            }
            return new ChangeHead(revision,pin(db,scope,revision).sequence());
        } catch(RuntimeException damaged){return null;}
        finally{db.endTransaction();}
    }

    long snapshotSequence(ReadScope scope,CoreFactLedger.Head expected) {
        if(scope==null || expected==null || scope.epoch()!=expected.epoch())return -1;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            try(var row=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!row.moveToFirst() || row.getLong(0)!=expected.epoch() || row.getLong(1)!=expected.revision())return -1;
            }
            return pin(db,scope,expected.revision()).sequence();
        }catch(RuntimeException damaged){return -1;}
        finally{db.endTransaction();}
    }

    /** Owner-local amended meal detail; null means the visible fact cannot be revalidated. */
    Map<String,BigDecimal> originalMealPortions(ReadScope scope,CoreFactLedger.Head expected,
                                                long sequence,Fact visible) {
        if(scope==null || expected==null || scope.epoch()!=expected.epoch() || sequence<=0
            || visible==null || !visible.amended() || !(visible.payload() instanceof WorkingFactPayload.MealFact now)
            || visible.id()==null || !visible.id().matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return null;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            try(var row=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!row.moveToFirst() || row.getLong(0)!=expected.epoch() || row.getLong(1)!=expected.revision())return null;
            }
            var pinned=pin(db,scope,expected.revision());
            if(pinned.sequence()!=sequence)return null;
            var original=factById(db,scope.profile(),visible.id(),expected.revision());
            if(original==null || !(original.payload() instanceof WorkingFactPayload.MealFact before)
                || !visible.equals(effective(pinned,original)))return null;
            if(!Objects.equals(before.meal().planId(),now.meal().planId())
                || before.meal().items().size()!=now.meal().items().size())return null;
            var byId=new HashMap<String,FactCodec.MealLine>();
            for(var line:before.meal().items())byId.put(line.rowId(),line);
            var changed=new HashMap<String,BigDecimal>();
            for(var line:now.meal().items()){
                var prior=byId.get(line.rowId());
                if(prior==null || !prior.productId().equals(line.productId()) || prior.unit()!=line.unit()
                    || !prior.source().equals(line.source()) || !prior.version().equals(line.version()))return null;
                if(prior.portion().compareTo(line.portion())!=0)changed.put(line.rowId(),prior.portion());
            }
            return Map.copyOf(changed);
        }catch(RuntimeException invalid){return null;}
        finally{db.endTransaction();}
    }

    Page page(ReadScope scope, Query query, Continuation continuation) {
        Objects.requireNonNull(scope);
        Objects.requireNonNull(query);
        if (continuation != null && (!scope.equals(continuation.scope) || !query.equals(continuation.query)))
            return Page.denied(Status.WRONG_CONTINUATION);
        var d = ledger.getWritableDatabase();
        d.beginTransactionNonExclusive();
        try {
            long epoch;
            long revision;
            try (var c = d.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",
                    new String[]{scope.profile()})) {
                if (!c.moveToFirst()) return Page.denied(Status.ABSENT);
                epoch = c.getLong(0);
                revision = c.getLong(1);
            }
            if (epoch != scope.epoch()) return Page.denied(Status.STALE_EPOCH);
            if (continuation != null && continuation.revision != revision)
                return Page.denied(Status.STALE_SNAPSHOT);
            var pinned=pin(d,scope,revision);
            if(continuation!=null && continuation.correctionSequence!=pinned.sequence())
                return Page.denied(Status.STALE_SNAPSHOT);
            return read(d, scope, query, revision, pinned, continuation);
        } catch (RuntimeException invalid) { return Page.denied(Status.DAMAGED_RECORD); }
        finally { d.endTransaction(); }
    }

    private Page read(SQLiteDatabase d, ReadScope scope, Query query, long revision, Pinned pinned, Continuation continuation) {
        var args = new ArrayList<>(List.of(scope.profile(), order(query.fromInclusive()), order(query.toExclusive())));
        String indexClause = "";
        if (continuation != null) {
            indexClause = " AND (occurred_order_utc > ? OR (occurred_order_utc = ? AND fact_id > ?))";
            args.add(continuation.when); args.add(continuation.when); args.add(continuation.id);
        }
        // Visible rows may be sparse: bound raw scan independently of visible limit.
        int scanLimit=pinned.snapshot()==IDENTITY && query.kind()==JournalKind.ALL?query.limit():Math.max(100,query.limit());
        args.add(Integer.toString(scanLimit+1));
        var rows = new ArrayList<Fact>(query.limit());
        boolean more;
        Fact lastScanned=null;
        int scanned=0;
        try (var c = d.rawQuery("SELECT fact_id,revision,occurred_at_utc,confirmed_at_utc,kind,meal_fact_id,payload,occurred_order_utc" +
            " FROM core_fact WHERE profile_id=? AND occurred_order_utc>=? AND occurred_order_utc<?" +
            indexClause + " ORDER BY occurred_order_utc,fact_id LIMIT ?",args.toArray(String[]::new))) {
            more = c.moveToFirst();
            while (more && scanned < scanLimit && rows.size() < query.limit()) {
                lastScanned=parse(c,revision);
                var value=effective(pinned,lastScanned);
                if(value!=null && query.kind().includes(value.payload()))rows.add(value);
                scanned++;
                more=c.moveToNext();
            }
        }
        var next=more?new Continuation(scope,query,revision,pinned.sequence(),order(lastScanned.occurred()),lastScanned.id()):null;
        return new Page(Status.OK,revision,pinned.sequence(),rows,next);
    }

    /** Newest owner facts in one pinned read. Null means incomplete/unavailable, never partial history. */
    List<Fact> newest(ReadScope scope,CoreFactLedger.Head expected,long expectedSequence,Instant asOf) {
        if(scope==null || expected==null || asOf==null || scope.epoch()!=expected.epoch())return null;
        var d=ledger.getWritableDatabase();
        d.beginTransactionNonExclusive();
        try {
            try(var u=d.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!u.moveToFirst() || u.getLong(0)!=expected.epoch() || u.getLong(1)!=expected.revision())return null;
            }
            var pinned=pin(d,scope,expected.revision());
            if(pinned.sequence()!=expectedSequence)return null;
            var found=new ArrayList<Fact>(10);
            String sql="SELECT fact_id,revision,occurred_at_utc,confirmed_at_utc,kind,meal_fact_id,payload,occurred_order_utc FROM core_fact WHERE profile_id=? AND occurred_order_utc<=? ORDER BY occurred_order_utc DESC,fact_id DESC LIMIT 101";
            try(var c=d.rawQuery(sql,new String[]{scope.profile(),order(asOf)})){
                int scanned=0;
                while(c.moveToNext()){
                    if(++scanned>100)return null;
                    var row=effective(pinned,parse(c,expected.revision()));
                    if(row!=null)found.add(row);
                    if(found.size()==10)break;
                }
            }
            return List.copyOf(found);
        }catch(RuntimeException unavailable){return null;}
        finally{d.endTransaction();}
    }

    private static final int MAX_NUTRITION_MEALS=500;
    // One additional SQL row is a sentinel. Never read more than 1000 raw meal candidates.
    private static final int MAX_PROJECTED_NUTRITION_SCAN=999;
    record MissingNutrients(int carbs,int protein,int fat,int energy) {}
    record Nutrition(int meals,boolean tooMany,java.math.BigDecimal carbs,java.math.BigDecimal protein,
                     java.math.BigDecimal fat,java.math.BigDecimal energy,MissingNutrients missing) {}

    /** Exact owner-local aggregation, within one unchanged snapshot and a bounded read. */
    Nutrition nutrition(ReadScope scope,CoreFactLedger.Head expected,Query period) {
        return nutrition(scope,expected,0,period);
    }
    Nutrition nutrition(ReadScope scope,CoreFactLedger.Head expected,long expectedCorrectionSequence,Query period) {
        if(scope==null || expected==null || period==null || scope.epoch()!=expected.epoch())return null;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            try(var c=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!c.moveToFirst() || c.getLong(0)!=expected.epoch() || c.getLong(1)!=expected.revision())return null;
            }
            var pinned=pin(db,scope,expected.revision());
            if(pinned.sequence()!=expectedCorrectionSequence)return null;
            int scanLimit=pinned.snapshot()==IDENTITY?MAX_NUTRITION_MEALS:MAX_PROJECTED_NUTRITION_SCAN;
            var total=new java.math.BigDecimal[]{java.math.BigDecimal.ZERO,java.math.BigDecimal.ZERO,
                java.math.BigDecimal.ZERO,java.math.BigDecimal.ZERO};
            int meals=0, scanned=0;
            var missing=new int[4];
            try(var c=db.rawQuery("SELECT fact_id,revision,occurred_at_utc,confirmed_at_utc,kind,meal_fact_id,payload,occurred_order_utc"
                +" FROM core_fact WHERE profile_id=? AND occurred_order_utc>=? AND occurred_order_utc<? AND kind='MEAL'"
                +" ORDER BY occurred_order_utc,fact_id LIMIT ?",
                new String[]{scope.profile(),order(period.fromInclusive()),order(period.toExclusive()),
                    Integer.toString(scanLimit+1)})){
                while(c.moveToNext()){
                    if(++scanned>scanLimit)return new Nutrition(0,true,null,null,null,null,null);
                    var fact=effective(pinned,parse(c,expected.revision()));
                    if(fact==null)continue;
                    if(!(fact.payload() instanceof WorkingFactPayload.MealFact meal))return null;
                    if(++meals>MAX_NUTRITION_MEALS)return new Nutrition(0,true,null,null,null,null,null);
                    var n=meal.meal().totals();
                    var v=new java.math.BigDecimal[]{n.carbsG(),n.proteinG(),n.fatG(),n.kcal()};
                    for(int i=0;i<total.length;i++){
                        if(v[i]==null)missing[i]++;
                        else total[i]=total[i].add(v[i]);
                    }
                }
            }
            // The known subtotal is never exposed as a period total if any record is unknown.
            for(int i=0;i<total.length;i++)if(missing[i]!=0)total[i]=null;
            return new Nutrition(meals,false,total[0],total[1],total[2],total[3],
                new MissingNutrients(missing[0],missing[1],missing[2],missing[3]));
        } catch(RuntimeException invalid){return null;}
        finally { db.endTransaction(); }
    }

    /** Exact owner-local lookup; never falls back to a neighboring row. Caller authorizes the scope. */
    Fact exactFact(ReadScope scope,CoreFactLedger.Head expected,long sequence,String factId) {
        if(scope==null || expected==null || scope.epoch()!=expected.epoch() || sequence<0
            || factId==null || !factId.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return null;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            try(var row=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!row.moveToFirst() || row.getLong(0)!=expected.epoch() || row.getLong(1)!=expected.revision())return null;
            }
            var pinned=pin(db,scope,expected.revision());
            if(pinned.sequence()!=sequence)return null;
            var original=factById(db,scope.profile(),factId,expected.revision());
            return original==null?null:effective(pinned,original);
        }catch(RuntimeException invalid){return null;}
        finally{db.endTransaction();}
    }

    /** Owner-only local navigation: resolve the exact persisted link under the same snapshot. */
    Fact linkedMeal(ReadScope scope,CoreFactLedger.Head expected,String injectionId) {
        return linkedMeal(scope,expected,0,injectionId);
    }
    Fact linkedMeal(ReadScope scope,CoreFactLedger.Head expected,long expectedCorrectionSequence,String injectionId) {
        if(scope==null || expected==null || scope.epoch()!=expected.epoch()
            || injectionId==null || !injectionId.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return null;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try{
            try(var row=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!row.moveToFirst() || row.getLong(0)!=expected.epoch() || row.getLong(1)!=expected.revision())return null;
            }
            var pinned=pin(db,scope,expected.revision());
            if(pinned.sequence()!=expectedCorrectionSequence)return null;
            var originalSource=factById(db,scope.profile(),injectionId,expected.revision());
            var source=originalSource==null?null:effective(pinned,originalSource);
            if(source==null || !(source.payload() instanceof WorkingFactPayload.InjectionFact shot)
                || shot.injection().mealFactId()==null)return null;
            var originalTarget=factById(db,scope.profile(),shot.injection().mealFactId(),expected.revision());
            var target=originalTarget==null?null:effective(pinned,originalTarget);
            return target!=null && target.payload() instanceof WorkingFactPayload.MealFact?target:null;
        }catch(RuntimeException invalid){return null;}
        finally{db.endTransaction();}
    }
    enum LinkedDayStatus { COMPLETE, TOO_MANY, UNAVAILABLE }
    record LinkedDay(LinkedDayStatus status,List<Fact> injections) {}
    private static final int MAX_LINK_DAY_ROWS=100;

    /** Only the explicitly selected meal's local day; no inference or partial list. */
    LinkedDay linkedInjectionsOnMealDay(ReadScope scope,CoreFactLedger.Head expected,long sequence,
                                         String mealId,java.time.ZoneId zone) {
        var unavailable=new LinkedDay(LinkedDayStatus.UNAVAILABLE,List.of());
        if(scope==null || expected==null || zone==null || scope.epoch()!=expected.epoch()
            || mealId==null || !mealId.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return unavailable;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            try(var row=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!row.moveToFirst() || row.getLong(0)!=expected.epoch() || row.getLong(1)!=expected.revision())return unavailable;
            }
            var pinned=pin(db,scope,expected.revision());
            if(pinned.sequence()!=sequence)return unavailable;
            var stored=factById(db,scope.profile(),mealId,expected.revision());
            var meal=stored==null?null:effective(pinned,stored);
            if(meal==null || !(meal.payload() instanceof WorkingFactPayload.MealFact))return unavailable;
            var day=meal.occurred().atZone(zone).toLocalDate();
            var from=order(day.atStartOfDay(zone).toInstant());
            var to=order(day.plusDays(1).atStartOfDay(zone).toInstant());
            var matches=new ArrayList<Fact>();
            try(var rows=db.rawQuery(
                "SELECT fact_id,revision,occurred_at_utc,confirmed_at_utc,kind,meal_fact_id,payload,occurred_order_utc"
                +" FROM core_fact INDEXED BY core_fact_period WHERE profile_id=? AND occurred_order_utc>=? AND occurred_order_utc<?"
                +" ORDER BY occurred_order_utc,fact_id LIMIT "+(MAX_LINK_DAY_ROWS+1),new String[]{scope.profile(),from,to})){
                int scanned=0;
                while(rows.moveToNext()){
                    if(++scanned>MAX_LINK_DAY_ROWS)return new LinkedDay(LinkedDayStatus.TOO_MANY,List.of());
                    if(!mealId.equals(rows.getString(5)))continue;
                    var shot=effective(pinned,parse(rows,expected.revision()));
                    if(shot==null)continue;
                    if(!(shot.payload() instanceof WorkingFactPayload.InjectionFact injection)
                        || !mealId.equals(injection.injection().mealFactId()))return unavailable;
                    matches.add(shot);
                }
            }
            return new LinkedDay(LinkedDayStatus.COMPLETE,List.copyOf(matches));
        }catch(RuntimeException invalid){return unavailable;}
        finally{db.endTransaction();}
    }

    private static Fact factById(SQLiteDatabase db,String profile,String id,long revision){
        try(var c=db.rawQuery("SELECT fact_id,revision,occurred_at_utc,confirmed_at_utc,kind,meal_fact_id,payload,occurred_order_utc"
            +" FROM core_fact WHERE profile_id=? AND fact_id=?",new String[]{profile,id})){
            return c.moveToFirst()?parse(c,revision):null;
        }
    }
    private static Fact parse(Cursor c,long revision) {
        var occurred=Instant.parse(c.getString(2));
        var confirmed=Instant.parse(c.getString(3));
        long rowRevision=c.getLong(1);
        var mealId=c.getString(5);
        var payload=WorkingFactPayload.decode(c.getBlob(6));
        if(!order(occurred).equals(c.getString(7)) || occurred.isAfter(confirmed) || rowRevision<1 || rowRevision>revision ||
            !(("MEAL".equals(c.getString(4)) && mealId==null && payload instanceof WorkingFactPayload.MealFact) ||
              ("INJECTION".equals(c.getString(4)) && payload instanceof WorkingFactPayload.InjectionFact shot &&
                Objects.equals(mealId,shot.injection().mealFactId()))))
            throw new IllegalArgumentException("Damaged fact");
        return new Fact(c.getString(0),rowRevision,occurred,confirmed,payload);
    }

    private static String order(Instant value) {
        String key = ORDER.format(value);
        if (key.length() != 30 || key.startsWith("0000")) throw new IllegalArgumentException("Date outside supported UTC range");
        return key;
    }
}
