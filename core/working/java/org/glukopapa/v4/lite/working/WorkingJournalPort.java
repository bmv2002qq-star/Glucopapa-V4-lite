package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.os.Binder;
import android.os.SystemClock;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import static org.glukopapa.v4.lite.working.WorkingJournalReader.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Decision;

/** Narrow journal summary port. Does not export a component or accept an epoch from a client. */
final class WorkingJournalPort {
    private static final long TTL_MS = 120_000;
    private static final int MAX_CURSORS = 64;
    interface ActiveProfile { ReadScope current(); }
    interface Authorization { int authorizedUid(String profile, int api); }
    enum Code { OK, DENIED, BAD_QUERY, RESTART, UNAVAILABLE }
    record Entry(String id, Instant occurred, String kind, boolean amended) {
        Entry(String id,Instant occurred,String kind){this(id,occurred,kind,false);}
    }
    record Reply(Code code, List<Entry> entries, String next) {
        Reply { entries = List.copyOf(entries); }
        static Reply empty(Code code) { return new Reply(code,List.of(),null); }
    }
    record View(Reply page, Nutrition nutrition,String changeTag) {
        static View empty(Code code) { return new View(Reply.empty(code),null,null); }
    }
    enum Change { UNCHANGED, CHANGED, DENIED, BAD_QUERY, UNAVAILABLE }
    private record Ticket(int uid, ReadScope scope, Query query, Continuation position, long expiry) {}

    private final ActiveProfile active;
    private final Authorization auth;
    private final WorkingJournalReader reader;
    private final LongSupplier elapsed;
    private final SecureRandom random = new SecureRandom();
    private final byte[] tagKey=new byte[32];
    private final LinkedHashMap<String,Ticket> issued = new LinkedHashMap<>();

    static WorkingJournalPort forBinder(Context context, WorkingIpcGate.RegistryStore registry,
            ActiveProfile active, WorkingJournalReader reader) {
        return new WorkingJournalPort(active,(profile,api) -> {
            int uid = Binder.getCallingUid();
            return AndroidWorkingCaller.check(context,registry,WorkingIpcGate.PortOfCall.READ_JOURNAL,profile,api)
                == Decision.ALLOW ? uid : -1;
        },reader,SystemClock::elapsedRealtime);
    }

    WorkingJournalPort(ActiveProfile active, Authorization auth, WorkingJournalReader reader, LongSupplier elapsed) {
        this.active = Objects.requireNonNull(active);
        this.auth = Objects.requireNonNull(auth);
        this.reader = Objects.requireNonNull(reader);
        this.elapsed = Objects.requireNonNull(elapsed);
        random.nextBytes(tagKey);
    }

    synchronized Reply read(int api, String profile, String from, String to, int limit, String cursor) {
        return readView(api,profile,from,to,limit,cursor,false,false).page();
    }

    /** A separate first-page read gives one snapshot to the page and bounded totals. */
    synchronized View readWithNutrition(int api,String profile,String from,String to,int limit) {
        return readView(api,profile,from,to,limit,null,true,false);
    }

    synchronized View readTagged(int api,String profile,String from,String to,int limit,String cursor,boolean withNutrition) {
        return readView(api,profile,from,to,limit,cursor,withNutrition,true);
    }

    synchronized Change checkSnapshot(int api,String profile,String previousTag) {
        int uid=auth.authorizedUid(profile,api);
        if(uid<=0)return Change.DENIED;
        var scope=active.current();
        if(scope==null || !scope.profile().equals(profile))return Change.DENIED;
        if(previousTag==null || !previousTag.matches("[0-9a-f]{64}"))return Change.BAD_QUERY;
        try{
            var head=reader.changeHead(scope);
            if(!scope.equals(active.current()) || auth.authorizedUid(profile,api)!=uid)return Change.DENIED;
            if(head==null)return Change.UNAVAILABLE;
            var current=changeTag(uid,scope,head.revision(),head.correctionSequence());
            return MessageDigest.isEqual(HexFormat.of().parseHex(current),HexFormat.of().parseHex(previousTag))
                ? Change.UNCHANGED : Change.CHANGED;
        }catch(android.database.sqlite.SQLiteException e){return Change.UNAVAILABLE;}
    }

    private String changeTag(int uid,ReadScope scope,long revision,long sequence) {
        try{
            var mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(tagKey,"HmacSHA256"));
            mac.update(ByteBuffer.allocate(28).putInt(uid).putLong(scope.epoch()).putLong(revision).putLong(sequence).array());
            mac.update(scope.profile().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal());
        }catch(java.security.GeneralSecurityException impossible){
            throw new IllegalStateException("Snapshot tag unavailable",impossible);
        }
    }

    private View readView(int api,String profile,String from,String to,int limit,String cursor,boolean withNutrition,boolean tagged) {
        int uid = auth.authorizedUid(profile,api);
        if (uid <= 0) return View.empty(Code.DENIED);
        ReadScope scope = active.current();
        if (scope == null || !scope.profile().equals(profile)) return View.empty(Code.DENIED);
        Query query;
        try {
            if (from == null || to == null || from.length() > 35 || to.length() > 35 ||
                (cursor != null && (cursor.length() != 48 || !cursor.matches("[0-9a-f]{48}"))))
                return View.empty(Code.BAD_QUERY);
            query = new Query(Instant.parse(from),Instant.parse(to),limit);
        } catch (java.time.DateTimeException | IllegalArgumentException e) {
            return View.empty(Code.BAD_QUERY);
        }
        long now = elapsed.getAsLong();
        issued.values().removeIf(ticket -> ticket.expiry() <= now || !ticket.scope().equals(scope));
        Continuation position = null;
        if (cursor != null) {
            Ticket ticket = issued.get(cursor);
            if (ticket == null || ticket.uid() != uid || !ticket.query().equals(query))
                return View.empty(Code.RESTART);
            issued.remove(cursor);
            position = ticket.position();
        }
        try {
            Page page = reader.page(scope,query,position);
            if (!scope.equals(active.current()) || auth.authorizedUid(profile,api) != uid)
                return View.empty(Code.DENIED);
            return switch (page.status()) {
                case OK -> {
                    Nutrition nutrition = null;
                    if (withNutrition) {
                        // The reader checks this exact epoch/revision inside its aggregate transaction.
                        nutrition=reader.nutrition(scope,new CoreFactLedger.Head(scope.epoch(),page.revision()),page.correctionSequence(),query);
                        if (!scope.equals(active.current()) || auth.authorizedUid(profile,api) != uid)
                            yield View.empty(Code.DENIED);
                        if (nutrition==null) yield View.empty(Code.RESTART);
                    }
                    List<Entry> entries = page.facts().stream().map(f -> new Entry(f.id(),f.occurred(),
                        f.payload() instanceof WorkingFactPayload.MealFact ? "MEAL" : "INJECTION",f.amended())).toList();
                    yield new View(new Reply(Code.OK,entries,page.next() == null ? null : issue(uid,scope,query,page.next())),nutrition,
                        tagged ? changeTag(uid,scope,page.revision(),page.correctionSequence()) : null);
                }
                case WRONG_CONTINUATION, STALE_EPOCH, STALE_SNAPSHOT -> View.empty(Code.RESTART);
                case ABSENT, DAMAGED_RECORD -> View.empty(Code.UNAVAILABLE);
            };
        } catch (android.database.sqlite.SQLiteException e) {
            return View.empty(Code.UNAVAILABLE);
        }
    }

    private String issue(int uid, ReadScope scope, Query query, Continuation position) {
        byte[] bytes = new byte[24];
        String token;
        do {
            random.nextBytes(bytes);
            token = HexFormat.of().formatHex(bytes);
        } while (issued.containsKey(token));
        if (issued.size() >= MAX_CURSORS) issued.remove(issued.keySet().iterator().next());
        issued.put(token,new Ticket(uid,scope,query,position,elapsed.getAsLong()+TTL_MS));
        return token;
    }
}
