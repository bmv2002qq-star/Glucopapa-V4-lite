package org.glukopapa.v4.lite.journal;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Independent journal projection. All input must come from an authenticated CORE adapter. */
public final class JournalProjection {
    private static final long MAX=9007199254740991L;
    public enum Kind { CGM, MEAL, INJECTION }
    public enum State { CONFIRMED, VOIDED }
    public record Stamp(String profile,long epoch,long revision) {
        public Stamp {
            if(!id(profile) || !valid(epoch) || !valid(revision)) throw new IllegalArgumentException("Invalid stamp");
        }
    }
    public record Fact(String id,String profile,Kind kind,State state,long version) {
        public Fact {
            if(!JournalProjection.id(id) || !JournalProjection.id(profile) || kind==null || state==null ||
                    !valid(version) || version==0) throw new IllegalArgumentException("Invalid fact");
        }
    }
    public record Change(long revision,int ordinal,Fact fact) {
        public Change {
            if(!valid(revision) || revision==0 || ordinal<0 || fact==null) throw new IllegalArgumentException("Invalid change");
        }
    }
    public record Page(Stamp stamp,long afterRevision,List<Change> changes,String nextCursor,boolean transferComplete) {
        public Page {
            Objects.requireNonNull(stamp); changes=List.copyOf(changes);
            if(!valid(afterRevision) || changes.size()>500 || transferComplete!=(nextCursor==null) ||
                    (!transferComplete && (changes.isEmpty() || nextCursor.isBlank() || nextCursor.length()>2048)))
                throw new IllegalArgumentException("Invalid page");
        }
    }
    public record View(Stamp stamp,Map<String,Fact> facts,boolean fresh) {}
    private Stamp committed;
    private Map<String,Fact> facts=Map.of();
    private boolean fresh;
    private Batch batch;
    private final int maxFacts,maxPages;
    private static final class Batch {
        final Stamp target;
        final long after;
        final Map<String,Fact> working;
        final HashSet<String> seenCursors=new HashSet<>();
        long lastRevision;
        int lastOrdinal=-1,pages;
        String expectedCursor;
        Batch(Stamp target,long after,Map<String,Fact> facts) {
            this.target=target; this.after=after; this.lastRevision=after;
            this.working=new HashMap<>(facts);
        }
    }
    public JournalProjection(int maxFacts,int maxPages) {
        if(maxFacts<1 || maxPages<1) throw new IllegalArgumentException();
        this.maxFacts=maxFacts; this.maxPages=maxPages;
    }
    private static boolean id(String s) { return s!=null && !s.isBlank() && s.length()<=256; }
    private static boolean valid(long n) { return n>=0 && n<=MAX; }
    public synchronized View view() { return new View(committed,facts,fresh); }
    public synchronized void invalidate() { batch=null; fresh=false; }
    public synchronized void clearProfile() { batch=null; fresh=false; committed=null; facts=Map.of(); }
    /** Caller must have assembled the entire verified snapshot. No incomplete selection is accepted. */
    public synchronized void replace(Stamp stamp,List<Fact> snapshot,boolean selectionComplete,boolean transferComplete) {
        invalidate();
        if(stamp==null) throw new IllegalArgumentException("Missing stamp");
        if(committed!=null && !committed.profile().equals(stamp.profile())) clearProfile();
        if(!selectionComplete || !transferComplete || snapshot==null || snapshot.size()>maxFacts)
            throw new IllegalArgumentException("Incomplete snapshot");
        if(committed!=null && (stamp.epoch()<committed.epoch() ||
                (stamp.epoch()==committed.epoch() && stamp.revision()<committed.revision())))
            throw new IllegalArgumentException("Old snapshot");
        Map<String,Fact> next=new HashMap<>();
        for(Fact fact:snapshot) {
            if(fact==null || !stamp.profile().equals(fact.profile()) || next.putIfAbsent(fact.id(),fact)!=null)
                throw new IllegalArgumentException("Invalid snapshot fact");
        }
        committed=stamp; facts=Map.copyOf(next); fresh=true;
    }
    public synchronized void begin(Stamp target) {
        invalidate();
        if(target!=null && committed!=null && !committed.profile().equals(target.profile())) clearProfile();
        if(target==null || committed==null || target.epoch()!=committed.epoch() ||
                target.revision()<committed.revision()) throw new IllegalStateException("Full snapshot required");
        batch=new Batch(target,committed.revision(),facts);
    }
    public synchronized void append(String usedCursor,Page page) {
        if(batch==null) throw new IllegalStateException("No active chain");
        try {
            Batch b=batch;
            if(page==null || !b.target.equals(page.stamp()) || page.afterRevision()!=b.after ||
                    !Objects.equals(usedCursor,b.expectedCursor) || ++b.pages>maxPages)
                throw new IllegalArgumentException("Wrong chain");
            if(page.nextCursor()!=null && !b.seenCursors.add(page.nextCursor()))
                throw new IllegalArgumentException("Repeated cursor");
            for(Change change:page.changes()) {
                Fact f=change.fact();
                if(change.revision()<=b.after || change.revision()>b.target.revision() ||
                   change.revision()<b.lastRevision ||
                   (change.revision()==b.lastRevision && change.ordinal()<=b.lastOrdinal) ||
                   !b.target.profile().equals(f.profile())) throw new IllegalArgumentException("Wrong change order/scope");
                Fact previous=b.working.get(f.id());
                if(previous==null ? f.version()!=1 : previous.kind()!=f.kind() || previous.version()==MAX || f.version()!=previous.version()+1)
                    throw new IllegalArgumentException("Missing/conflicting version");
                b.working.put(f.id(),f);
                if(b.working.size()>maxFacts) throw new IllegalArgumentException("Projection capacity");
                b.lastRevision=change.revision(); b.lastOrdinal=change.ordinal();
            }
            b.expectedCursor=page.nextCursor();
            if(page.transferComplete()) {
                facts=Map.copyOf(b.working); committed=b.target; fresh=true; batch=null;
            }
        } catch(RuntimeException e) { invalidate(); throw e; }
    }
}
