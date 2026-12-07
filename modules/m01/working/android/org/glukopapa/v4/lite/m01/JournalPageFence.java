package org.glukopapa.v4.lite.m01;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One bounded read snapshot. IDs remain unique even after older rows leave the screen. */
final class JournalPageFence {
    enum Decision { ACCEPT, LIMIT, INVALID }
    private final int limit;
    private final Set<String> ids=new HashSet<>(), cursors=new HashSet<>();
    private boolean finished;

    JournalPageFence(int limit) {
        if(limit<=0)throw new IllegalArgumentException("positive limit required");
        this.limit=limit;
    }
    void reset(){ids.clear();cursors.clear();finished=false;}
    Decision append(List<String> page,String next){
        if(finished || next!=null && (page.isEmpty() || cursors.contains(next)))return Decision.INVALID;
        var pending=new HashSet<String>();
        for(var id:page)if(id==null || ids.contains(id) || !pending.add(id))return Decision.INVALID;
        if(pending.size()>limit-ids.size()){
            finished=true;
            return Decision.LIMIT;
        }
        ids.addAll(pending);
        if(next!=null)cursors.add(next);
        finished=next==null;
        return Decision.ACCEPT;
    }
    boolean exhausted(String next){return ids.size()==limit && next!=null;}
}
