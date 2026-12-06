package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.net.Uri;
import android.database.Cursor;
import java.util.*;

final class JournalPagesProof{
    static final String BASE="content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot-v3";
    record Page(List<String> ids,List<Long> revisions,long revision,long epoch,String asOf,int offset,int limit,String next,boolean complete){}
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static Page read(Context c,String query){
        try(Cursor cur=c.getContentResolver().query(Uri.parse(BASE+query),null,null,null,null)){
            check(cur!=null,"Null page");
            var b=cur.getExtras();
            check(b.getInt("schemaVersion")==3&&b.getBoolean("selectionComplete")&&"NOT_PROVEN".equals(b.getString("realHistoryStatus")),"Page metadata");
            var ids=new ArrayList<String>();var revs=new ArrayList<Long>();
            while(cur.moveToNext()){ids.add(cur.getString(0));revs.add(cur.getLong(6));}
            return new Page(ids,revs,b.getLong("revision"),b.getLong("epoch"),b.getString("asOfUtc"),b.getInt("offset"),b.getInt("pageSize"),b.getString("nextCursor"),b.getBoolean("transferComplete"));
        }
    }
    static void denied(Context c,String query){
        boolean rejected=false;
        try{read(c,query);}catch(RuntimeException expected){rejected=true;}
        check(rejected,"Invalid cursor accepted");
    }
    static String run(Context c,String mode,String token){
        if(mode.equals("disabled")){
            denied(c,"?limit=2");
            boolean blocked=false;
            try{TypedJournalClient.revisionStatus(c,0,7);}catch(SecurityException expected){blocked=true;}
            check(blocked,"Revision port disabled");return "disabled denied";
        }
        if(mode.equals("restartDenied")||mode.equals("staleDenied")||mode.equals("revokedDenied")){
            check(token!=null&&token.matches("[a-f0-9]{64}"),"Test token");
            denied(c,"?cursor="+token);return mode;
        }
        if(mode.endsWith("Token")){
            var page=read(c,"?limit=1");check(page.next()!=null,"Expected continuation");return page.next();
        }
        boolean corrected=mode.equals("corrected");
        check(corrected||mode.equals("full"),"Mode");
        for(String invalid:List.of("?limit=0","?limit=501","?limit=2&limit=3","?limit=2&cursor="+"0".repeat(64),"?cursor="+"0".repeat(64)))denied(c,invalid);
        Page first=read(c,"?limit=2"),p=first;
        check(first.revision()==(corrected?7:5)&&first.epoch()==0&&first.offset()==0&&first.limit()==2&&!first.complete()&&first.ids().size()==2,"First page");
        var ids=new ArrayList<>(p.ids());var revs=new ArrayList<>(p.revisions());
        int offset=2;
        while(p.next()!=null){
            String old=p.next();
            p=read(c,"?cursor="+old);
            check(p.revision()==first.revision()&&p.epoch()==first.epoch()&&p.asOf().equals(first.asOf())&&p.offset()==offset&&p.limit()==2,"Pinned snapshot");
            check(p.complete()==(p.next()==null),"Completion");
            ids.addAll(p.ids());revs.addAll(p.revisions());offset+=p.ids().size();
            denied(c,"?cursor="+old);
        }
        check(p.complete()&&ids.size()==5&&new HashSet<>(ids).size()==5,"All unique rows");
        for(int i=1;i<revs.size();i++)check(revs.get(i)>revs.get(i-1),"Ordered revisions");
        var whole=read(c,"?limit=500");check(whole.complete()&&whole.next()==null&&whole.ids().equals(ids)&&whole.revisions().equals(revs),"Equivalent full snapshot");
        check(TypedJournalClient.revisionStatus(c,first.epoch(),first.revision()).equals("UNCHANGED"),"Current checkpoint");
        check(TypedJournalClient.revisionStatus(c,first.epoch(),first.revision()-1).equals("REFRESH_REQUIRED"),"Changed checkpoint");
        check(TypedJournalClient.revisionStatus(c,first.epoch()+1,first.revision()).equals("RESTORE_CHANGED"),"Different epoch");
        check(TypedJournalClient.revisionStatus(c,first.epoch(),first.revision()+1).equals("INVALID_CHECKPOINT"),"Future checkpoint");
        var period=new org.glukopapa.v4.lite.journal.JournalReport.Period(java.time.Instant.parse("2025-12-31T00:00:00Z"),java.time.Instant.parse("2026-01-02T00:00:00Z"));
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var report=TypedJournalClient.readPages(period,2,uri->{calls.incrementAndGet();return c.getContentResolver().query(uri,null,null,null,null);});
        check(calls.get()==3&&report.report().rows().size()==5&&report.revision()==first.revision(),"Actual complete-chain client");
        var failCalls=new java.util.concurrent.atomic.AtomicInteger();
        boolean denied=false;
        try{TypedJournalClient.readPages(period,2,uri->{
            if(failCalls.incrementAndGet()==2)throw new IllegalStateException("Injected lost continuation");
            return c.getContentResolver().query(uri,null,null,null,null);
        });}catch(IllegalStateException expected){denied=true;}
        check(denied&&failCalls.get()==2,"Partial chain not published");
        return "five rows; pinned asOf/revision/epoch; complete ordered pages; replay and malformed denied; actual three-page client; partial chain rejected";
    }
}
