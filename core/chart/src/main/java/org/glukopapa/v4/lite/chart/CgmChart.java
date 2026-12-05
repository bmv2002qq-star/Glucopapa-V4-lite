package org.glukopapa.v4.lite.chart;
import java.time.*;
import java.util.*;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;

/** Historical graph projection, not prediction or treatment advice. */
public final class CgmChart {
    private CgmChart(){}
    public record Point(Instant measured,BigDecimal mmolL,String eventId){}
    public record Gap(Instant measured,String reason){}
    public record Latest(Instant measured,Quality quality,Freshness freshness,BigDecimal mmolL){}
    public record Graph(List<List<Point>> segments,List<Gap> gaps,Latest latest,boolean historyProven){}
    public static Graph project(String profile,String source,Instant start,Instant end,Instant now,
            Duration maxGap,Duration maxAge,List<Reading> history){
        if(profile==null||profile.isBlank()||source==null||source.isBlank()||start==null||end==null||
            now==null||!start.isBefore(end)||end.isAfter(now)||maxGap==null||maxGap.isNegative()||maxGap.isZero()||
            maxAge==null||maxAge.isNegative()||maxAge.isZero()||history==null||history.size()>10000)
            throw new IllegalArgumentException("Invalid chart input");
        var byTime=new TreeMap<Instant,List<Reading>>();
        var ids=new HashMap<Key,Reading>();
        for(Reading r:history){
            if(r==null||r.key()==null||r.raw()==null||r.quality()==null||r.received()==null)
                throw new IllegalArgumentException("Malformed reading");
            if(!profile.equals(r.key().profile())||!source.equals(r.key().sourceId()))continue;
            if(!Objects.equals(r.key().eventId(),r.raw().eventId()))throw new IllegalArgumentException("Wrong event identity");
            if(r.raw().measured().isBefore(start)||!r.raw().measured().isBefore(end))continue;
            Reading prior=ids.putIfAbsent(r.key(),r);
            if(prior!=null){
                if(!prior.equals(r))throw new IllegalArgumentException("Conflicting event identity");
                continue;
            }
            byTime.computeIfAbsent(r.raw().measured(),x->new ArrayList<>()).add(r);
        }
        var segments=new ArrayList<List<Point>>();var current=new ArrayList<Point>();var gaps=new ArrayList<Gap>();
        Instant previous=null;Latest latest=null;
        for(var item:byTime.entrySet()){
            Instant at=item.getKey();List<Reading> rows=item.getValue();
            Reading r=rows.get(0);
            boolean valid=rows.size()==1&&r.quality()==Quality.VALID&&r.normalizedMmolL()!=null&&
                r.normalizedMmolL().signum()>0&&!r.received().isAfter(now);
            if(!valid){
                if(!current.isEmpty()){segments.add(List.copyOf(current));current.clear();}
                gaps.add(new Gap(at,rows.size()>1?"TIMESTAMP_CONFLICT":r.quality()==Quality.VALID?"INVALID_CANONICAL":r.quality().name()));
                latest=new Latest(at,rows.size()>1||r.quality()==Quality.VALID?Quality.INVALID:r.quality(),Freshness.UNKNOWN,null);
                previous=null;continue;
            }
            if(previous!=null&&Duration.between(previous,at).compareTo(maxGap)>0){
                if(!current.isEmpty()){segments.add(List.copyOf(current));current.clear();}
                gaps.add(new Gap(at,"MISSING_INTERVAL"));
            }
            current.add(new Point(at,r.normalizedMmolL(),r.raw().eventId()));
            latest=new Latest(at,Quality.VALID,CgmIntake.freshness(r,now,maxAge),r.normalizedMmolL());
            previous=at;
        }
        if(!current.isEmpty())segments.add(List.copyOf(current));
        return new Graph(List.copyOf(segments),List.copyOf(gaps),latest,false);
    }
}
