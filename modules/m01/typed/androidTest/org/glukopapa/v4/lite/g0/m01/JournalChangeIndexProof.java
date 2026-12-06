package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.net.Uri;
import java.util.*;
final class JournalChangeIndexProof{
    static final String BASE="content://org.glukopapa.v4.lite.g0.core.typedjournal/changes-index-v1";
    static final String Q="?epoch=0&afterRevision=0";
    record Event(long revision,String id,String owner,String kind,long version,String state){}
    record Page(List<Event> rows,long revision,String asOf,int offset,int limit,String next,boolean complete,boolean refresh){}
    static void check(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    static Page read(Context c,String q,long after){
        try(var cursor=c.getContentResolver().query(Uri.parse(BASE+q),null,null,null,null)){
            check(cursor!=null,"Null changes");
            check(Arrays.equals(cursor.getColumnNames(),new String[]{"revision","ordinal","id","owner","kind","version","state"}),"Metadata columns");
            var b=cursor.getExtras();
            check(b.getInt("schemaVersion")==1&&"TEST".equals(b.getString("scope"))&&"synthetic-p1".equals(b.getString("profile"))&&b.getLong("epoch")==0&&b.getLong("afterRevision")==after&&"NOT_PROVEN".equals(b.getString("realHistoryStatus")),"Change stamp");
            var list=new ArrayList<Event>();while(cursor.moveToNext()){
                check(cursor.getInt(1)==0,"Ordinal");
                list.add(new Event(cursor.getLong(0),cursor.getString(2),cursor.getString(3),cursor.getString(4),cursor.getLong(5),cursor.getString(6)));
            }
            return new Page(list,b.getLong("revision"),b.getString("asOfUtc"),b.getInt("offset"),b.getInt("pageSize"),b.getString("nextCursor"),b.getBoolean("transferComplete"),b.getBoolean("refreshRequired"));
        }
    }
    static void denied(Context c,String q){
        boolean rejected=false;try(var cursor=c.getContentResolver().query(Uri.parse(BASE+q),null,null,null,null)){}catch(RuntimeException e){rejected=true;}
        check(rejected,"Unexpected change access "+q);
    }
    static String run(Context c,String mode,String token){
        if(mode.equals("disabled")){denied(c,Q+"&limit=2");return "disabled denied";}
        if(mode.equals("denied")){denied(c,Q+"&cursor="+token);return "old change token denied";}
        if(mode.endsWith("Token")){var p=read(c,Q+"&limit=1",0);check(p.next()!=null,"Continuation required");return p.next();}
        boolean corrected=mode.equals("corrected");check(corrected||mode.equals("full"),"Mode");
        long head=corrected?7:5;
        for(String invalid:List.of("?epoch=1&afterRevision=0&limit=2","?epoch=0&afterRevision=8&limit=2",Q+"&limit=0",Q+"&limit=501",Q+"&limit=2&limit=3",Q+"&limit=2&profile=synthetic-p2",Q+"&cursor="+"0".repeat(64)))denied(c,invalid);
        var first=read(c,Q+"&limit=2",0);var p=first;var events=new ArrayList<Event>();
        for(;;){
            check(p.revision()==head&&p.asOf().equals(first.asOf())&&p.limit()==2&&p.offset()==events.size()&&p.refresh()&&p.complete()==(p.next()==null),"Pinned index");
            events.addAll(p.rows());if(p.next()==null)break;
            String old=p.next();p=read(c,Q+"&cursor="+old,0);denied(c,Q+"&cursor="+old);
        }
        check(events.size()==head,"Event count");for(int n=0;n<events.size();n++)check(events.get(n).revision()==n+1,"Ordered revisions");
        if(corrected){
            check(events.get(5).id().equals(events.get(0).id())&&events.get(5).version()==2&&events.get(5).state().equals("VOIDED"),"Void event");
            check(events.get(6).id().equals(events.get(1).id())&&events.get(6).version()==2&&events.get(6).state().equals("CONFIRMED"),"Replacement event");
        }
        var suffix=read(c,"?epoch=0&afterRevision=5&limit=500",5);
        check(suffix.complete()&&suffix.rows().equals(events.subList(5,events.size())),"Suffix");
        var empty=read(c,"?epoch=0&afterRevision="+head+"&limit=1",head);
        check(empty.complete()&&empty.rows().isEmpty()&&!empty.refresh(),"Unchanged checkpoint");
        var cross=read(c,Q+"&limit=1",0);denied(c,"?epoch=0&afterRevision=1&cursor="+cross.next());
        var snapshot=JournalPagesProof.read(c,"?limit=1");denied(c,Q+"&cursor="+snapshot.next());
        return "ordered immutable change index; original and corrected versions; pinned pages; strict checkpoint and cursor isolation";
    }
}
