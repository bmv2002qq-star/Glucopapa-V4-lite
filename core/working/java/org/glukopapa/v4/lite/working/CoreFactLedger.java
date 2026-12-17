package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Private working CORE storage, not an Android endpoint. Call only after an authenticated
 * CORE boundary validates a typed fact and freezes its payload. No profiles or facts are seeded.
 * An exception during commit is not evidence that the request failed; recover by scoped lookup.
 */
final class CoreFactLedger extends SQLiteOpenHelper {
    static final String DB = "v4-working-ledger.db";
    static final long MAX_SAFE = 9_007_199_254_740_991L;
    private final Context context;
    private final TrialMigration migration;
    private final boolean existingV1Upgrade;
    private record LedgerMode(TrialMigration migration,boolean existingV1Upgrade){}
    private static volatile LedgerMode mode;
    interface TrialMigration {void upgrade(Context c,SQLiteDatabase db)throws IOException;}
    static synchronized void registerIsolatedV2(TrialMigration m) {register(m,true);}
    static synchronized void registerFreshFunctionalV2(TrialMigration m) {register(m,false);}
    static boolean allowAuxiliaryV1Upgrade() {
        var selected=mode;
        return selected==null || selected.existingV1Upgrade();
    }
    private static void register(TrialMigration migration,boolean existingV1Upgrade) {
        if(mode!=null)throw new IllegalStateException("Journal mode already selected");
        mode=new LedgerMode(java.util.Objects.requireNonNull(migration),existingV1Upgrade);
    }
    enum Kind { MEAL, INJECTION }
    enum Status { COMMITTED, NOT_FOUND, PROFILE_ABSENT, STALE_EPOCH, CONFLICT, INVALID_MEAL_LINK }
    record Head(long epoch, long revision) {}
    record Receipt(Status status, String factId, long revision, String digest) {
        static Receipt absent(Status status) { return new Receipt(status, null, 0, null); }
    }
    record Scope(String profile, String owner, long epoch, String requestId) {
        Scope {
            id(profile);
            id(requestId);
            if (!"M02".equals(owner) && !"M03".equals(owner)) throw new IllegalArgumentException("Invalid owner");
            if (epoch < 0 || epoch > MAX_SAFE) throw new IllegalArgumentException("Invalid epoch");
        }
    }
    record Command(Scope scope, Kind kind, Instant occurred, Instant confirmed,
                   String mealFactId, byte[] payload) {
        Command {
            if (scope == null || kind == null || occurred == null || confirmed == null ||
                occurred.isAfter(confirmed) || occurred.toString().length() > 30 || confirmed.toString().length() > 30 ||
                (kind == Kind.MEAL) != scope.owner().equals("M02") ||
                (mealFactId != null && (kind != Kind.INJECTION || !uuid(mealFactId))) ||
                payload == null || payload.length == 0 || payload.length > 131_072)
                throw new IllegalArgumentException("Invalid confirmed fact envelope");
            payload = payload.clone();
        }
        @Override public byte[] payload() { return payload.clone(); }
    }
    CoreFactLedger(Context c) {this(c,mode);}
    private CoreFactLedger(Context c,LedgerMode selected) {
        super(c.getApplicationContext(), DB, null, selected==null?1:2);
        context=c.getApplicationContext();
        migration=selected==null?null:selected.migration();
        existingV1Upgrade=selected!=null && selected.existingV1Upgrade();
    }
    @Override public void onConfigure(SQLiteDatabase d) { d.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase d) {
        try (var in = context.getAssets().open("v4-working-ledger-v1.sql")) {
            byte[] schema = in.readNBytes(16_385);
            if (schema.length > 16_384) throw new IllegalStateException("Working ledger schema limit");
            for (String s : new String(schema, StandardCharsets.UTF_8).split("(?m)^-- @statement$")) {
                if (!s.isBlank()) d.execSQL(s.trim());
            }
            if(migration!=null){d.setVersion(1);migration.upgrade(context,d);}
        } catch (IOException e) { throw new IllegalStateException("Working ledger schema unavailable", e); }
    }
    @Override public void onUpgrade(SQLiteDatabase d, int oldVersion, int newVersion) {
        if(migration==null || !existingV1Upgrade || oldVersion!=1 || newVersion!=2)
            throw new IllegalStateException("No approved working ledger migration");
        try{migration.upgrade(context,d);}
        catch(IOException e){throw new IllegalStateException("Trial ledger migration unavailable",e);}
    }

    /** Only explicit owner-approved CORE setup calls this; opening the db creates no profile. */
    boolean initializeProfile(String profile) {
        id(profile);
        var d = getWritableDatabase();
        d.beginTransaction();
        try {
            if (head(d, profile) != null) return false;
            var row = new ContentValues();
            row.put("profile_id", profile);
            row.put("epoch", 0);
            row.put("revision", 0);
            d.insertOrThrow("core_profile", null, row);
            d.setTransactionSuccessful();
            return true;
        } finally { d.endTransaction(); }
    }
    Head head(String profile) { id(profile); return head(getReadableDatabase(), profile); }
    private static Head head(SQLiteDatabase d, String profile) {
        try (var q = d.rawQuery("SELECT epoch,revision FROM core_profile WHERE profile_id=?", new String[]{profile})) {
            return q.moveToFirst() ? new Head(q.getLong(0), q.getLong(1)) : null;
        }
    }
    Receipt lookup(Scope k) {
        var d = getWritableDatabase();
        d.beginTransactionNonExclusive();
        try {
            var h = head(d, k.profile());
            if (h == null) return Receipt.absent(Status.PROFILE_ABSENT);
            if (h.epoch() != k.epoch()) return Receipt.absent(Status.STALE_EPOCH);
            return find(d, k);
        } finally { d.endTransaction(); }
    }
    private static Receipt find(SQLiteDatabase d, Scope k) {
        try (var q = d.rawQuery(
            "SELECT fact_id, revision, request_digest FROM core_fact WHERE profile_id=? AND epoch=? AND owner=? AND request_id=?",
            new String[]{k.profile(), Long.toString(k.epoch()), k.owner(), k.requestId()})) {
            return q.moveToFirst() ? new Receipt(Status.COMMITTED, q.getString(0), q.getLong(1), q.getString(2))
                                  : Receipt.absent(Status.NOT_FOUND);
        }
    }
    enum SessionMealStatus { ZERO, ONE, MULTIPLE, REFUSED }
    record SessionMeal(String requestId, Receipt receipt) {}
    record SessionMeals(SessionMealStatus status, java.util.List<SessionMeal> meals) {}
    private static SessionMeals refusedSessionMeals(){
        return new SessionMeals(SessionMealStatus.REFUSED, java.util.List.of());
    }
    /** Query only the fenced current snapshot. Never infer a relationship from order or time. */
    SessionMeals readSessionMeals(String profile, java.util.UUID session, MealLinkFence fence){
        id(profile);
        if(session==null||fence==null||fence.head()==null||fence.head().epoch()<0)return refusedSessionMeals();
        var d=getReadableDatabase();
        d.beginTransactionNonExclusive();
        try {
            var h=head(d,profile);
            if(h==null||!matchesMealFence(d,profile,h,fence))return refusedSessionMeals();
            String base="q17:"+session;
            String prefix=base+":";
            var meals=new java.util.ArrayList<SessionMeal>();
            var ids=new java.util.HashSet<String>();
            try(var q=d.rawQuery(
                "SELECT request_id FROM core_fact WHERE profile_id=? AND epoch=? AND owner='M02' AND kind='MEAL' "+
                "AND request_id>=? AND request_id<? ORDER BY request_id LIMIT 33",
                new String[]{profile,Long.toString(h.epoch()),prefix,base+";"})){
                while(q.moveToNext()){
                    String request=q.getString(0);
                    if(meals.size()==32||request==null||!request.startsWith(prefix)||!uuid(request.substring(prefix.length())))
                        return refusedSessionMeals();
                    var receipt=find(d,new Scope(profile,"M02",h.epoch(),request));
                    if(receipt.status()!=Status.COMMITTED||receipt.factId()==null||!uuid(receipt.factId())||
                        receipt.revision()<1||receipt.revision()>h.revision()||receipt.digest()==null||
                        !receipt.digest().matches("[0-9a-f]{64}")||!ids.add(receipt.factId()))return refusedSessionMeals();
                    meals.add(new SessionMeal(request,receipt));
                }
            }
            return new SessionMeals(meals.isEmpty()?SessionMealStatus.ZERO:
                meals.size()==1?SessionMealStatus.ONE:SessionMealStatus.MULTIPLE,java.util.List.copyOf(meals));
        }finally{d.endTransaction();}
    }
    record MealLinkFence(Head head,long sequence) {}
    boolean mealLinkStillCurrent(String profile,String id,MealLinkFence fence){
        var d=getReadableDatabase();d.beginTransactionNonExclusive();
        try{
            if(!matchesMealFence(d,profile,head(d,profile),fence))return false;
            try(var q=d.rawQuery("SELECT 1 FROM core_fact f WHERE f.profile_id=? AND f.fact_id=? AND f.kind='MEAL' AND NOT EXISTS (SELECT 1 FROM core_correction_event c WHERE c.profile_id=f.profile_id AND c.fact_id=f.fact_id AND c.state='VOIDED')",new String[]{profile,id})){
                return q.moveToFirst();
            }
        }finally{d.endTransaction();}
    }
    private static boolean matchesMealFence(SQLiteDatabase d,String profile,Head head,MealLinkFence fence){
        if(fence==null||!fence.head().equals(head)||d.getVersion()!=2)return false;
        try(var q=d.rawQuery("SELECT COALESCE(MAX(sequence),0) FROM core_correction_event WHERE profile_id=?",new String[]{profile})){
            return q.moveToFirst() && q.getLong(0)==fence.sequence();
        }
    }
    Receipt append(Command cmd) {return append(cmd,null);}
    Receipt append(Command cmd,MealLinkFence fence) {
        var k = cmd.scope();
        var hash = digest(cmd);
        var d = getWritableDatabase();
        d.beginTransactionNonExclusive();
        try {
            var h = head(d, k.profile());
            if (h == null) return Receipt.absent(Status.PROFILE_ABSENT);
            if (h.epoch() != k.epoch()) return Receipt.absent(Status.STALE_EPOCH);
            var prior = find(d, k);
            if (prior.status() == Status.COMMITTED)
                return prior.digest().equals(hash) ? prior : Receipt.absent(Status.CONFLICT);
            if(fence!=null && (cmd.mealFactId()==null || !matchesMealFence(d,k.profile(),h,fence)))
                return Receipt.absent(Status.INVALID_MEAL_LINK);
            if (cmd.mealFactId() != null) {
                // The original meal is retained for audit. Reject a voided target in the same
                // write transaction as the new link, without changing repeat receipt lookup.
                String activeMeal="SELECT 1 FROM core_fact f WHERE f.profile_id=? AND f.fact_id=? AND f.kind='MEAL'";
                if (d.getVersion()==2) activeMeal+=" AND NOT EXISTS (SELECT 1 FROM core_correction_event c"
                    +" WHERE c.profile_id=f.profile_id AND c.fact_id=f.fact_id AND c.state='VOIDED')";
                try (var q = d.rawQuery(activeMeal,new String[]{k.profile(),cmd.mealFactId()})) {
                    if (!q.moveToFirst()) return Receipt.absent(Status.INVALID_MEAL_LINK);
                }
            }
            if (h.revision() >= MAX_SAFE) throw new IllegalStateException("Working ledger revision exhausted");
            var id = UUID.randomUUID().toString();
            var revision = h.revision() + 1;
            var v = new ContentValues();
            v.put("profile_id", k.profile());
            v.put("fact_id", id);
            v.put("kind", cmd.kind().name());
            v.put("owner", k.owner());
            v.put("epoch", k.epoch());
            v.put("revision", revision);
            v.put("request_id", k.requestId());
            v.put("request_digest", hash);
            v.put("occurred_at_utc", cmd.occurred().toString());
            v.put("confirmed_at_utc", cmd.confirmed().toString());
            v.put("meal_fact_id", cmd.mealFactId());
            v.put("payload", cmd.payload());
            d.insertOrThrow("core_fact", null, v);
            d.setTransactionSuccessful();
            return new Receipt(Status.COMMITTED, id, revision, hash);
        } finally { d.endTransaction(); }
    }
    static String digest(Command cmd) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeUTF("V4_WORKING_FACT_LEDGER_V1");
            out.writeUTF(cmd.scope().profile());
            out.writeUTF(cmd.scope().owner());
            out.writeLong(cmd.scope().epoch());
            out.writeUTF(cmd.scope().requestId());
            out.writeUTF(cmd.kind().name());
            out.writeUTF(cmd.occurred().toString());
            out.writeUTF(cmd.confirmed().toString());
            out.writeUTF(cmd.mealFactId() == null ? "" : cmd.mealFactId());
            byte[] payload = cmd.payload();
            out.writeInt(payload.length);
            out.write(payload);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("Working ledger digest unavailable", e);
        }
    }
    private static void id(String x) {
        if (x == null || !x.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"))
            throw new IllegalArgumentException("Invalid ledger id");
    }
    private static boolean uuid(String x) {
        return x.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }
}
