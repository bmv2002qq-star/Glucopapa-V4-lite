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
    static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot-v2");
    record Snapshot(String profile,long revision,long epoch,Instant asOf,Report report,Map<String,String> links,Map<String,String> sources) {}
    static Snapshot read(Context context,Period period){
        try(Cursor c=context.getContentResolver().query(URI,null,null,null,null)){
            if(c==null)throw new IllegalStateException("Snapshot unavailable");
            String[] expected={"id","profile","owner","kind","version","occurred","revision","carbs","insulin_class","recorded_units","meal_id","normalized_mmol_l","quality","freshness","source","state"};
            if(!Arrays.equals(expected,c.getColumnNames()))throw new IllegalStateException("Unsupported journal schema");
            var extras=c.getExtras();
            if(extras.getInt("schemaVersion",-1)!=2)throw new IllegalStateException("Unsupported journal version");
            for(String key:List.of("profile","revision","epoch","selectionComplete","transferComplete","realHistoryStatus","asOfUtc"))
                if(!extras.containsKey(key))throw new IllegalStateException("Missing snapshot metadata");
            String profile=extras.getString("profile");
            long rev=extras.getLong("revision"),epoch=extras.getLong("epoch");
            if(!"synthetic-p1".equals(profile)||rev<0||epoch<0||
                !extras.getBoolean("selectionComplete")||!extras.getBoolean("transferComplete")||
                !"NOT_PROVEN".equals(extras.getString("realHistoryStatus")))throw new IllegalStateException("Invalid snapshot");
            Instant asOf=Instant.parse(extras.getString("asOfUtc"));
            var facts=new ArrayList<Fact>();var links=new HashMap<String,String>();var sources=new HashMap<String,String>();
            var mealIds=new HashSet<String>();long previous=0;
            while(c.moveToNext()){
                if(facts.size()>=1500)throw new IllegalStateException("Snapshot too large");
                String id=c.getString(0),owner=c.getString(2),kind=c.getString(3);
                long rowRev=c.getLong(6);
                if(c.isNull(4)||c.isNull(15))throw new IllegalStateException("Missing version/state");
                long version=c.getLong(4);State state=State.valueOf(c.getString(15));
                if(version<1||version>rowRev||(version==1&&state!=State.CONFIRMED))
                    throw new IllegalStateException("Invalid version/state");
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
                }else if("CGM".equals(kind)&&"M00".equals(owner)){
                    if(!c.isNull(7)||!c.isNull(8)||!c.isNull(9)||!c.isNull(10)||c.isNull(12)||c.isNull(13)||c.isNull(14)||version!=1||state!=State.CONFIRMED)
                        throw new IllegalStateException("Invalid CGM fields");
                    Quality q=Quality.valueOf(c.getString(12));Freshness fresh=Freshness.valueOf(c.getString(13));
                    if(q!=Quality.VALID&&(!c.isNull(11)||fresh!=Freshness.UNKNOWN))throw new IllegalStateException("Uncertain CGM value");
                    payload=new Cgm(c.isNull(11)?null:new BigDecimal(c.getString(11)),q,fresh);
                    sources.put(id,c.getString(14));
                }else throw new IllegalStateException("Unexpected kind/owner");
                if(!"CGM".equals(kind))for(int col=11;col<=14;col++)if(!c.isNull(col))throw new IllegalStateException("Unexpected CGM fields");
                facts.add(new Fact(id,profile,version,Instant.parse(c.getString(5)),state,payload));
            }
            if(!mealIds.containsAll(links.values()))throw new IllegalStateException("Missing linked fact in complete snapshot");
            var report=JournalReport.create(profile,period,new Coverage(true,true,History.NOT_PROVEN),facts);
            return new Snapshot(profile,rev,epoch,asOf,report,Map.copyOf(links),Map.copyOf(sources));
        }
    }
}
