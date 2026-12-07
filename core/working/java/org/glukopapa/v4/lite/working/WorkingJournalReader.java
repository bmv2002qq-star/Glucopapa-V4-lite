package org.glukopapa.v4.lite.working;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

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
    record Query(Instant fromInclusive, Instant toExclusive, int limit) {
        Query {
            if (fromInclusive == null || toExclusive == null || !fromInclusive.isBefore(toExclusive) ||
                Duration.between(fromInclusive, toExclusive).compareTo(MAX_PERIOD) > 0 || limit < 1 || limit > 50)
                throw new IllegalArgumentException("Invalid bounded journal query");
            order(fromInclusive);
            order(toExclusive);
        }
    }
    record Fact(String id, long revision, Instant occurred, Instant confirmed,
                WorkingFactPayload.Payload payload) {}
    record Page(Status status, long revision, List<Fact> facts, Continuation next) {
        Page { facts = List.copyOf(facts); }
        private static Page denied(Status status) { return new Page(status, 0, List.of(), null); }
    }
    static final class Continuation {
        private final ReadScope scope;
        private final Query query;
        private final long revision;
        private final String when, id;
        private Continuation(ReadScope scope, Query query, long revision, String when, String id) {
            this.scope = scope; this.query = query; this.revision = revision; this.when = when; this.id = id;
        }
    }
    private final CoreFactLedger ledger;
    WorkingJournalReader(CoreFactLedger ledger) { this.ledger = Objects.requireNonNull(ledger); }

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
            return read(d, scope, query, revision, continuation);
        } finally { d.endTransaction(); }
    }

    private Page read(SQLiteDatabase d, ReadScope scope, Query query, long revision, Continuation continuation) {
        var args = new ArrayList<>(List.of(scope.profile(), order(query.fromInclusive()), order(query.toExclusive())));
        String indexClause = "";
        if (continuation != null) {
            indexClause = " AND (occurred_order_utc > ? OR (occurred_order_utc = ? AND fact_id > ?))";
            args.add(continuation.when); args.add(continuation.when); args.add(continuation.id);
        }
        args.add(Integer.toString(query.limit()+1));
        var rows = new ArrayList<Fact>(query.limit());
        boolean more;
        try (var c = d.rawQuery("SELECT fact_id,revision,occurred_at_utc,confirmed_at_utc,kind,meal_fact_id,payload,occurred_order_utc" +
            " FROM core_fact WHERE profile_id=? AND occurred_order_utc>=? AND occurred_order_utc<?" +
            indexClause + " ORDER BY occurred_order_utc,fact_id LIMIT ?",args.toArray(String[]::new))) {
            more = c.moveToFirst();
            while (more && rows.size() < query.limit()) {
                try {
                    rows.add(parse(c,revision));
                } catch (java.time.DateTimeException | IllegalArgumentException e) {
                    return Page.denied(Status.DAMAGED_RECORD);
                }
                more = c.moveToNext();
            }
        }
        var last = rows.isEmpty() ? null : rows.get(rows.size()-1);
        var next = more ? new Continuation(scope,query,revision,order(last.occurred()),last.id()) : null;
        return new Page(Status.OK,revision,rows,next);
    }

    private static final int MAX_NUTRITION_MEALS=500;
    record MissingNutrients(int carbs,int protein,int fat,int energy) {}
    record Nutrition(int meals,boolean tooMany,java.math.BigDecimal carbs,java.math.BigDecimal protein,
                     java.math.BigDecimal fat,java.math.BigDecimal energy,MissingNutrients missing) {}

    /** Exact owner-local aggregation, within one unchanged snapshot and a bounded read. */
    Nutrition nutrition(ReadScope scope,CoreFactLedger.Head expected,Query period) {
        if(scope==null || expected==null || period==null || scope.epoch()!=expected.epoch())return null;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            try(var c=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!c.moveToFirst() || c.getLong(0)!=expected.epoch() || c.getLong(1)!=expected.revision())return null;
            }
            var total=new java.math.BigDecimal[]{java.math.BigDecimal.ZERO,java.math.BigDecimal.ZERO,
                java.math.BigDecimal.ZERO,java.math.BigDecimal.ZERO};
            int meals=0;
            var missing=new int[4];
            try(var c=db.rawQuery("SELECT fact_id,revision,occurred_at_utc,confirmed_at_utc,kind,meal_fact_id,payload,occurred_order_utc"
                +" FROM core_fact WHERE profile_id=? AND occurred_order_utc>=? AND occurred_order_utc<? AND kind='MEAL'"
                +" ORDER BY occurred_order_utc,fact_id LIMIT ?",
                new String[]{scope.profile(),order(period.fromInclusive()),order(period.toExclusive()),
                    Integer.toString(MAX_NUTRITION_MEALS+1)})){
                while(c.moveToNext()){
                    if(++meals>MAX_NUTRITION_MEALS)return new Nutrition(0,true,null,null,null,null,null);
                    var fact=parse(c,expected.revision());
                    if(!(fact.payload() instanceof WorkingFactPayload.MealFact meal))return null;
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
        } catch(java.time.DateTimeException|IllegalArgumentException invalid){return null;}
        finally { db.endTransaction(); }
    }

    /** Owner-only local navigation: resolve the exact persisted link under the same snapshot. */
    Fact linkedMeal(ReadScope scope,CoreFactLedger.Head expected,String injectionId) {
        if(scope==null || expected==null || scope.epoch()!=expected.epoch()
            || injectionId==null || !injectionId.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return null;
        var db=ledger.getWritableDatabase();db.beginTransactionNonExclusive();
        try{
            try(var row=db.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?",new String[]{scope.profile()})){
                if(!row.moveToFirst() || row.getLong(0)!=expected.epoch() || row.getLong(1)!=expected.revision())return null;
            }
            var source=factById(db,scope.profile(),injectionId,expected.revision());
            if(source==null || !(source.payload() instanceof WorkingFactPayload.InjectionFact shot)
                || shot.injection().mealFactId()==null)return null;
            var target=factById(db,scope.profile(),shot.injection().mealFactId(),expected.revision());
            return target!=null && target.payload() instanceof WorkingFactPayload.MealFact?target:null;
        }catch(java.time.DateTimeException|IllegalArgumentException invalid){return null;}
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
