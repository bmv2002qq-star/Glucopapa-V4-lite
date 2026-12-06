package org.glukopapa.v4.lite.g0.core;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/** Private ephemeral cursor ledger. Caller must authorize every query before entering.
 * Only the bounded synthetic snapshot is paged; no persistent cache or real history proof.
 */
final class JournalPageSession{
    private static final long TTL=60_000;
    private static final int MAX=16;
    private final SecureRandom random=new SecureRandom();
    private final Map<String,Position> pending=new LinkedHashMap<>();
    record Position(int uid,String profile,String authority,long epoch,long revision,Instant asOf,int limit,int offset,long expires){}
    private static long clock(){return android.os.SystemClock.elapsedRealtime();}
    private void purge(long now){pending.values().removeIf(p->p.expires()<=now);}
    Position start(int uid,String profile,String authority,long epoch,long revision,Instant asOf,int limit){
        if(uid<0||epoch<0||revision<0||limit<1||limit>500||profile==null||authority==null||asOf==null)throw new IllegalArgumentException("Page stamp");
        return new Position(uid,profile,authority,epoch,revision,asOf,limit,0,clock()+TTL);
    }
    synchronized Position resume(String token,int uid,String profile,String authority,long epoch,long revision){
        long now=clock();purge(now);
        Position p=pending.get(token);
        if(p==null||p.uid()!=uid||!p.profile().equals(profile))throw new IllegalStateException("Page cursor unavailable");
        pending.remove(token);
        if(!p.authority().equals(authority)||p.epoch()!=epoch||p.revision()!=revision)throw new IllegalStateException("Page snapshot changed");
        return p;
    }
    synchronized String next(Position p,int offset){
        long now=clock();purge(now);
        if(p.expires()<=now||offset!=p.offset()+p.limit()||offset>1500)throw new IllegalStateException("Page expired or position");
        if(pending.size()>=MAX)throw new IllegalStateException("Too many page sessions");
        byte[] raw=new byte[32];String token;
        do{random.nextBytes(raw);token=HexFormat.of().formatHex(raw);}while(pending.containsKey(token));
        pending.put(token,new Position(p.uid(),p.profile(),p.authority(),p.epoch(),p.revision(),p.asOf(),p.limit(),offset,p.expires()));
        return token;
    }
}
