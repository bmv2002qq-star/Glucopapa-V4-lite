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
    private static final Uri PAGED=Uri.parse("content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot-v3");
    interface PageReader{Cursor query(Uri uri);}
    static Snapshot read(Context context,Period period){
        var snapshot=readPages(period,100,uri->context.getContentResolver().query(uri,null,null,null,null));
        requireCurrent(context,snapshot);
        return snapshot;
    }
    static String revisionStatus(Context context,long epoch,long revision){
        var request=new android.os.Bundle();request.putLong("epoch",epoch);request.putLong("revision",revision);
        var result=context.getContentResolver().call(PAGED,"revision-status-v1",null,request);
        if(result==null||!result.keySet().equals(Set.of("status"))||
           !(result.get("status") instanceof String status)||
           !Set.of("UNCHANGED","REFRESH_REQUIRED","RESTORE_CHANGED","INVALID_CHECKPOINT","NOT_AVAILABLE").contains(status))
            throw new IllegalStateException("Invalid revision status");
        return status;
    }
    static void requireCurrent(Context context,Snapshot snapshot){
        if(!"UNCHANGED".equals(revisionStatus(context,snapshot.epoch(),snapshot.revision())))
            throw new IllegalStateException("Journal snapshot no longer current");
    }
    static Snapshot readPages(Period period,int limit,PageReader reader){
        if(limit<1||limit>500)throw new IllegalArgumentException("Page size");
        Uri uri=PAGED.buildUpon().appendQueryParameter("limit",Integer.toString(limit)).build();
        String profile=null;long rev=-1,epoch=-1,previous=0;Instant asOf=null;
        var facts=new ArrayList<Fact>();var links=new HashMap<String,String>();var sources=new HashMap<String,String>();
        var mealIds=new HashSet<String>();var seenIds=new HashSet<String>();var seenTokens=new HashSet<String>();
        for(int page=0;page<=1500/limit;page++){
        try(Cursor c=reader.query(uri)){
            if(c==null)throw new IllegalStateException("Snapshot unavailable");
            String[] expected={"id","profile","owner","kind","version","occurred","revision","carbs","insulin_class","recorded_units","meal_id","normalized_mmol_l","quality","freshness","source","state"};
            if(!Arrays.equals(expected,c.getColumnNames()))throw new IllegalStateException("Unsupported journal schema");
            var extras=c.getExtras();
            if(!extras.keySet().equals(Set.of("schemaVersion","profile","revision","epoch","selectionComplete","transferComplete","realHistoryStatus","asOfUtc","pageSize","offset","nextCursor"))||
                !Integer.valueOf(3).equals(extras.get("schemaVersion"))||!Integer.valueOf(limit).equals(extras.get("pageSize"))||
                !Integer.valueOf(facts.size()).equals(extras.get("offset"))||!"synthetic-p1".equals(extras.get("profile"))||
                !(extras.get("revision") instanceof Long r)||r<0||r>9007199254740991L||
                !(extras.get("epoch") instanceof Long e)||e<0||e>9007199254740991L||
                !Boolean.TRUE.equals(extras.get("selectionComplete"))||!(extras.get("transferComplete") instanceof Boolean complete)||
                !"NOT_PROVEN".equals(extras.get("realHistoryStatus"))||!(extras.get("asOfUtc") instanceof String stamp))
                throw new IllegalStateException("Invalid page metadata");
            Instant at=Instant.parse(stamp);
            if(!at.toString().equals(stamp))throw new IllegalStateException("Noncanonical snapshot time");
            if(page==0){profile="synthetic-p1";rev=r;epoch=e;asOf=at;}
            else if(rev!=r||epoch!=e||!asOf.equals(at))throw new IllegalStateException("Snapshot changed");
            int before=facts.size();
            Object next=extras.get("nextCursor");
            if(complete?next!=null:!(next instanceof String n)||!n.matches("[a-f0-9]{64}")||!seenTokens.add(n))
                throw new IllegalStateException("Invalid continuation");
            while(c.moveToNext()){
                if(facts.size()>=1500)throw new IllegalStateException("Snapshot too large");
                String id=c.getString(0),owner=c.getString(2),kind=c.getString(3);
                long rowRev=c.getLong(6);
                if(c.isNull(4)||c.isNull(15))throw new IllegalStateException("Missing version/state");
                long version=c.getLong(4);State state=State.valueOf(c.getString(15));
                if(version<1||version>rowRev||(version==1&&state!=State.CONFIRMED))
                    throw new IllegalStateException("Invalid version/state");
                if(!profile.equals(c.getString(1))||id==null||!id.startsWith("synthetic-")||
                    !seenIds.add(id)||rowRev<=previous||rowRev>rev)throw new IllegalStateException("Row scope/order");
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
            int count=facts.size()-before;
            if(count>limit||(!complete&&count!=limit)||(page>0&&count==0))throw new IllegalStateException("Invalid page row count");
            if(complete){
                if(!mealIds.containsAll(links.values()))throw new IllegalStateException("Missing linked fact in complete snapshot");
                var report=JournalReport.create(profile,period,new Coverage(true,true,History.NOT_PROVEN),facts);
                return new Snapshot(profile,rev,epoch,asOf,report,Map.copyOf(links),Map.copyOf(sources));
            }
            uri=PAGED.buildUpon().appendQueryParameter("cursor",(String)next).build();
        }}
        throw new IllegalStateException("Incomplete journal chain");
    }
}
