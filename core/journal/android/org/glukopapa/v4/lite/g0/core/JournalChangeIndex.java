package org.glukopapa.v4.lite.g0.core;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import java.time.Instant;
import java.util.*;

/** TEST-only bounded historical change index. Not a fact payload or an incremental cache protocol.
 * Called under RegistryState lock after snapshot, changes, and page authorization.
 */
final class JournalChangeIndex {
    static final String URI="content://org.glukopapa.v4.lite.g0.core.typedjournal/changes-index-v1";
    private static final long MAX=9007199254740991L;
    private final JournalPageSession sessions=new JournalPageSession();
    private record Event(long revision,String id,String owner,String kind,long version,String state){}
    private static long number(Uri uri,String key){
        var v=uri.getQueryParameters(key);
        if(v.size()!=1||v.get(0)==null||!v.get(0).matches("0|[1-9][0-9]{0,15}"))throw new IllegalArgumentException("Change checkpoint");
        long n=Long.parseLong(v.get(0));
        if(n>MAX)throw new IllegalArgumentException("Change checkpoint");
        return n;
    }
    Cursor read(TypedFixtureStore store,Uri uri,int uid,String profile,String authority){
        var names=uri.getQueryParameterNames();
        boolean next=names.equals(Set.of("epoch","afterRevision","cursor"));
        if(!next&&!names.equals(Set.of("epoch","afterRevision","limit")))throw new IllegalArgumentException("Change parameters");
        long epoch=number(uri,"epoch"),after=number(uri,"afterRevision");
        int limit=0;String token=null;
        if(next){
            var tokens=uri.getQueryParameters("cursor");
            if(tokens.size()!=1||tokens.get(0)==null||!tokens.get(0).matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Change cursor");
            token=tokens.get(0);
        }else{
            long n=number(uri,"limit");
            if(n<1||n>500)throw new IllegalArgumentException("Change page size");
            limit=(int)n;
        }
        var db=store.getReadableDatabase();db.beginTransaction();
        try{
            long[] stamp=TypedFixtureStore.state(db);
            if(stamp[1]!=epoch||stamp[0]<after||stamp[0]>MAX)throw new IllegalStateException("Change checkpoint unavailable");
            // Separate session ledger and explicit checkpoint binding; no reuse of snapshot cursors.
            String bound=authority+":changes:"+after;
            var pos=next?sessions.resume(token,uid,profile,bound,epoch,stamp[0]):
                sessions.start(uid,profile,bound,epoch,stamp[0],Instant.now(),limit);
            // These tables retain immutable base events and all correction versions in the current epoch.
            // Settings and other profile events are intentionally excluded. Their revisions may create gaps.
            String sql="SELECT revision,id,owner,kind,version,'CONFIRMED' AS state FROM fact WHERE profile=? AND epoch=? AND revision>? AND revision<=? "+
                "UNION ALL SELECT revision,'synthetic-cgm:'||source||':'||event,'M00','CGM',1,'CONFIRMED' FROM cgm_reading WHERE profile=? AND epoch=? AND revision>? AND revision<=? "+
                "UNION ALL SELECT revision,id,owner,kind,version,state FROM correction_history WHERE profile=? AND epoch=? AND revision>? AND revision<=? ORDER BY revision LIMIT 1501";
            String[] a={profile,Long.toString(epoch),Long.toString(after),Long.toString(stamp[0])};
            String[] args=new String[12];for(int i=0;i<3;i++)System.arraycopy(a,0,args,i*4,4);
            var events=new ArrayList<Event>();long previous=after;
            try(var c=db.rawQuery(sql,args)){
                while(c.moveToNext()){
                    if(events.size()>=1500)throw new IllegalStateException("Change index limit; full snapshot required");
                    long rev=c.getLong(0),ver=c.getLong(4);String id=c.getString(1),owner=c.getString(2),kind=c.getString(3),state=c.getString(5);
                    boolean identity=("M02".equals(owner)&&"MEAL".equals(kind))||("M03".equals(owner)&&"INJECTION".equals(kind))||("M00".equals(owner)&&"CGM".equals(kind)&&ver==1);
                    if(rev<=previous||rev>stamp[0]||ver<1||ver>rev||id==null||!id.startsWith("synthetic-")||!identity||
                        !("CONFIRMED".equals(state)||("VOIDED".equals(state)&&ver>1)))throw new IllegalStateException("Change event integrity");
                    previous=rev;events.add(new Event(rev,id,owner,kind,ver,state));
                }
            }
            int offset=pos.offset();
            if(offset>events.size())throw new IllegalStateException("Change offset");
            int end=Math.min(events.size(),offset+pos.limit());
            var out=new MatrixCursor(new String[]{"revision","ordinal","id","owner","kind","version","state"});
            for(int i=offset;i<end;i++){
                var e=events.get(i);out.addRow(new Object[]{e.revision(),0,e.id(),e.owner(),e.kind(),e.version(),e.state()});
            }
            Bundle b=new Bundle();
            b.putInt("schemaVersion",1);b.putString("scope","TEST");b.putString("profile",profile);b.putLong("epoch",epoch);
            b.putLong("afterRevision",after);b.putLong("revision",stamp[0]);b.putString("asOfUtc",pos.asOf().toString());
            b.putInt("pageSize",pos.limit());b.putInt("offset",offset);b.putBoolean("transferComplete",end==events.size());
            b.putBoolean("refreshRequired",stamp[0]!=after);b.putString("realHistoryStatus","NOT_PROVEN");
            b.putString("nextCursor",end==events.size()?null:sessions.next(pos,end));
            out.setExtras(b);db.setTransactionSuccessful();return out;
        }finally{db.endTransaction();}
    }
}
