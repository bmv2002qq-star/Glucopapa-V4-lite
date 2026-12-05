package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.journal.JournalReport;
import org.glukopapa.v4.lite.journal.JournalReport.*;

/** Debug-only typed snapshot reader. No local persistent medical cache. */
final class TypedJournalClient {
    static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot");
    record Snapshot(String profile,long revision,long epoch,Report report,Map<String,String> links) {}
    static Snapshot read(Context context,Period period){
        try(Cursor c=context.getContentResolver().query(URI,null,null,null,null)){
            if(c==null)throw new IllegalStateException("Snapshot unavailable");
            var extras=c.getExtras();
            for(String key:List.of("profile","revision","epoch","selectionComplete","transferComplete","realHistoryStatus"))
                if(!extras.containsKey(key))throw new IllegalStateException("Missing snapshot metadata");
            String profile=extras.getString("profile");
            long rev=extras.getLong("revision"),epoch=extras.getLong("epoch");
            if(!"synthetic-p1".equals(profile)||rev<0||epoch<0||
                !extras.getBoolean("selectionComplete")||!extras.getBoolean("transferComplete")||
                !"NOT_PROVEN".equals(extras.getString("realHistoryStatus")))throw new IllegalStateException("Invalid snapshot");
            var facts=new ArrayList<Fact>();var links=new HashMap<String,String>();
            var mealIds=new HashSet<String>();long previous=0;
            while(c.moveToNext()){
                if(facts.size()>=500)throw new IllegalStateException("Snapshot too large");
                String id=c.getString(0),owner=c.getString(2),kind=c.getString(3);
                long rowRev=c.getLong(6);
                if(!profile.equals(c.getString(1))||id==null||!id.startsWith("synthetic-")||
                    rowRev<=previous||rowRev>rev)throw new IllegalStateException("Row scope/order");
                previous=rowRev;Payload payload;
                if("MEAL".equals(kind)&&"M02".equals(owner)){
                    if(!c.isNull(8)||!c.isNull(9)||!c.isNull(10))throw new IllegalStateException("Unexpected injection fields");
                    payload=new Meal(c.isNull(7)?null:new BigDecimal(c.getString(7)));mealIds.add(id);
                }else if("INJECTION".equals(kind)&&"M03".equals(owner)){
                    if(!c.isNull(7)||c.isNull(8)||c.isNull(9))throw new IllegalStateException("Invalid injection fields");
                    payload=new Injection(InsulinClass.valueOf(c.getString(8)),new BigDecimal(c.getString(9)));
                    if(!c.isNull(10))links.put(id,c.getString(10));
                }else throw new IllegalStateException("Unexpected kind/owner");
                facts.add(new Fact(id,profile,c.getLong(4),Instant.parse(c.getString(5)),State.CONFIRMED,payload));
            }
            if(!mealIds.containsAll(links.values()))throw new IllegalStateException("Missing linked fact in complete snapshot");
            var report=JournalReport.create(profile,period,new Coverage(true,true,History.NOT_PROVEN),facts);
            return new Snapshot(profile,rev,epoch,report,Map.copyOf(links));
        }
    }
}
