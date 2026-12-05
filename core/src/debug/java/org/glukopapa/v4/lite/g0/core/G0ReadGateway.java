package org.glukopapa.v4.lite.g0.core;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Internal synthetic read gateway. Caller is an INTERNAL test principal, not a Binder-authenticated identity. */
final class G0ReadGateway {
    record Caller(int uid,G0Store.Scope scope,long generation,boolean enabled,String installKey) {
        Caller(int uid,G0Store.Scope scope,long generation,boolean enabled) { this(uid,scope,generation,enabled,"internal-fixture"); }
    }
    record Page(G0Store.Stamp stamp,long afterRevision,List<G0Store.Change> rows,
                boolean transferComplete,String nextCursor) {}
    private record Cursor(Caller caller,G0Store.Stamp stamp,long after,long lastRevision,
                          int lastOrdinal,int limit,long expires) {}
    private final G0Store store;
    private final LongSupplier clock;
    private final long ttl;
    private final int capacity;
    private final HashMap<String,Cursor> cursors=new HashMap<>();
    G0ReadGateway(G0Store store,LongSupplier clock,long ttl,int capacity) {
        if(store==null || clock==null || ttl<=0 || capacity<=0) throw new IllegalArgumentException();
        this.store=store; this.clock=clock; this.ttl=ttl; this.capacity=capacity;
    }
    private void check(Caller c) {
        if(c==null || c.scope()==null || !c.enabled() || c.uid()<=0 || c.generation()<0 || c.installKey()==null || c.installKey().isBlank()) throw new SecurityException("Denied");
    }
    private void cleanup(long now) { cursors.entrySet().removeIf(e->e.getValue().expires()<=now); }
    synchronized Page first(Caller caller,long after,long epoch,int limit) {
        check(caller);
        if(limit<1 || limit>500 || after<0 || epoch<0) throw new IllegalArgumentException("Bad bounds");
        G0Store.Stamp s=store.snapshot();
        if(s.epoch()!=epoch || after>s.revision()) throw new G0Store.Unknown();
        long now=clock.getAsLong(); cleanup(now);
        return read(new Cursor(caller,s,after,after,-1,limit,Math.addExact(now,ttl)));
    }
    synchronized Page next(Caller caller,String token) {
        check(caller);
        if(token==null || token.length()!=36) throw new G0Store.Unknown();
        cleanup(clock.getAsLong());
        Cursor c=cursors.get(token);
        if(c==null) throw new G0Store.Unknown();
        if(!c.caller().equals(caller)) throw new SecurityException("Cursor principal mismatch");
        // Single use. A lost response requires a new first-page request, never a guessed checkpoint.
        cursors.remove(token);
        return read(c);
    }
    private Page read(Cursor c) {
        G0Store.Slice slice=store.changes(c.caller().scope(),c.stamp(),c.after(),c.lastRevision(),c.lastOrdinal(),c.limit());
        String token=null;
        if(!slice.complete()) {
            if(cursors.size()>=capacity) throw new IllegalStateException("Cursor capacity");
            G0Store.Change last=slice.rows().get(slice.rows().size()-1);
            do { token=UUID.randomUUID().toString(); } while(cursors.containsKey(token));
            cursors.put(token,new Cursor(c.caller(),c.stamp(),c.after(),last.revision(),last.ordinal(),c.limit(),c.expires()));
        }
        return new Page(c.stamp(),c.after(),slice.rows(),slice.complete(),token);
    }
}
