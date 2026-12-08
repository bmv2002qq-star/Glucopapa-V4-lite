package org.glukopapa.v4.lite.m01;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One bounded read snapshot. IDs remain unique even after older rows leave the screen. */
final class JournalPageFence {
    enum Decision { ACCEPT, LIMIT, INVALID }
    private final int limit, pageLimit;
    private final Set<String> ids=new HashSet<>(), cursors=new HashSet<>();
    private int pageCount;
    private boolean finished;

    JournalPageFence(int limit,int pageLimit) {
        if(limit<=0 || pageLimit<=0)throw new IllegalArgumentException("positive limits required");
        this.limit=limit;
        this.pageLimit=pageLimit;
    }
    void reset(){ids.clear();cursors.clear();pageCount=0;finished=false;}
    Decision append(List<String> page,String next){
        if(finished || next!=null && cursors.contains(next))return Decision.INVALID;
        if(pageCount==pageLimit){
            finished=true;
            return Decision.LIMIT;
        }
        var pending=new HashSet<String>();
        for(var id:page)if(id==null || ids.contains(id) || !pending.add(id))return Decision.INVALID;
        if(pending.size()>limit-ids.size()){
            finished=true;
            return Decision.LIMIT;
        }
        ids.addAll(pending);
        pageCount++;
        if(next!=null)cursors.add(next);
        finished=next==null;
        return Decision.ACCEPT;
    }
    boolean exhausted(String next){return next!=null && (ids.size()==limit || pageCount==pageLimit);}
}
