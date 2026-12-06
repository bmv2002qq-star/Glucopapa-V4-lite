package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import java.time.Instant;
import java.util.*;

/** Debug-only complete-chain metadata reader. Never applies changes to a snapshot or advances a durable checkpoint. */
final class JournalChangeClient {
    private static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.g0.core.typedjournal/changes-index-v1");
    private static final long MAX=9007199254740991L;
    private static final String[] COLUMNS={"revision","ordinal","id","owner","kind","version","state"};
    private static final Set<String> KEYS=Set.of("schemaVersion","scope","profile","epoch","afterRevision","revision","asOfUtc","pageSize","offset","transferComplete","refreshRequired","realHistoryStatus","nextCursor");
    record Event(long revision,String id,String owner,String kind,long version,String state){}
    record Index(long epoch,long afterRevision,long revision,Instant asOf,boolean refreshRequired,List<Event> events){}
    static Index read(Context c,long epoch,long after,int limit){
        Index result=readPages(epoch,after,limit,u->c.getContentResolver().query(u,null,null,null,null));
        if(!"UNCHANGED".equals(TypedJournalClient.revisionStatus(c,result.epoch(),result.revision())))
            throw new IllegalStateException("Change index no longer current");
        return result;
    }
    private static boolean id(String id){return id!=null&&id.length()<=512&&id.startsWith("synthetic-");}
    private static Uri.Builder request(long epoch,long after){
        return URI.buildUpon().appendQueryParameter("epoch",Long.toString(epoch)).appendQueryParameter("afterRevision",Long.toString(after));
    }
    static Index readPages(long epoch,long after,int limit,TypedJournalClient.PageReader reader){
        if(epoch<0||epoch>MAX||after<0||after>MAX||limit<1||limit>500)throw new IllegalArgumentException("Change request");
        Uri uri=request(epoch,after).appendQueryParameter("limit",Integer.toString(limit)).build();
        long head=-1,previous=after;Instant asOf=null;
        var events=new ArrayList<Event>();var heads=new HashMap<String,Event>();var tokens=new HashSet<String>();
        for(int page=0;page<=1500/limit;page++){
            try(Cursor c=reader.query(uri)){
                if(c==null||!Arrays.equals(COLUMNS,c.getColumnNames()))throw new IllegalStateException("Invalid change columns");
                var b=c.getExtras();
                if(!KEYS.equals(b.keySet())||!Integer.valueOf(1).equals(b.get("schemaVersion"))||!"TEST".equals(b.get("scope"))||
                    !"synthetic-p1".equals(b.get("profile"))||!"NOT_PROVEN".equals(b.get("realHistoryStatus"))||
                    !Long.valueOf(epoch).equals(b.get("epoch"))||!Long.valueOf(after).equals(b.get("afterRevision"))||
                    !(b.get("revision") instanceof Long r)||r<after||r>MAX||
                    !Boolean.valueOf(r!=after).equals(b.get("refreshRequired"))||
                    !Integer.valueOf(limit).equals(b.get("pageSize"))||!Integer.valueOf(events.size()).equals(b.get("offset"))||
                    !(b.get("transferComplete") instanceof Boolean complete)||!(b.get("asOfUtc") instanceof String stamp))
                    throw new IllegalStateException("Invalid change metadata");
                Instant at=Instant.parse(stamp);
                if(!at.toString().equals(stamp))throw new IllegalStateException("Noncanonical time");
                if(page==0){head=r;asOf=at;}else if(r!=head||!at.equals(asOf))throw new IllegalStateException("Change chain changed");
                Object next=b.get("nextCursor");
                if(complete?next!=null:!(next instanceof String n)||!n.matches("[a-f0-9]{64}")||!tokens.add(n))
                    throw new IllegalStateException("Invalid change cursor");
                int before=events.size();
                while(c.moveToNext()){
                    if(events.size()>=1500)throw new IllegalStateException("Change index too large");
                    for(int col:new int[]{0,1,5})if(c.getType(col)!=Cursor.FIELD_TYPE_INTEGER)throw new IllegalStateException("Change number type");
                    for(int col:new int[]{2,3,4,6})if(c.getType(col)!=Cursor.FIELD_TYPE_STRING)throw new IllegalStateException("Change text type");
                    long rev=c.getLong(0),version=c.getLong(5);String id=c.getString(2),owner=c.getString(3),kind=c.getString(4),state=c.getString(6);
                    boolean cgm="M00".equals(owner)&&"CGM".equals(kind)&&version==1;
                    boolean identity=cgm||("M02".equals(owner)&&"MEAL".equals(kind))||("M03".equals(owner)&&"INJECTION".equals(kind));
                    if(rev<=previous||rev>head||c.getLong(1)!=0||version<1||version>rev||!id(id)||!identity||
                        (cgm!=id.startsWith("synthetic-cgm:"))||!("CONFIRMED".equals(state)||("VOIDED".equals(state)&&version>1)))
                        throw new IllegalStateException("Invalid change event");
                    var old=heads.get(id);
                    if(old==null?after==0&&version!=1:!old.owner().equals(owner)||!old.kind().equals(kind)||old.version()+1!=version||!"CONFIRMED".equals(old.state()))
                        throw new IllegalStateException("Invalid change history");
                    var event=new Event(rev,id,owner,kind,version,state);
                    heads.put(id,event);events.add(event);previous=rev;
                }
                int count=events.size()-before;
                if(count>limit||(!complete&&count!=limit)||(page>0&&count==0))throw new IllegalStateException("Invalid change count");
                if(complete)return new Index(epoch,after,head,asOf,head!=after,List.copyOf(events));
                uri=request(epoch,after).appendQueryParameter("cursor",(String)next).build();
            }
        }
        throw new IllegalStateException("Incomplete change chain");
    }
}
