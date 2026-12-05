package org.glukopapa.v4.lite.cgm;
import java.math.*;
import java.time.*;
import java.util.*;

/** Independent recordkeeping normalization. No treatment calculations or source authentication. */
public final class CgmIntake {
    public static final String NORMALIZATION_VERSION="g0-conversion-1";
    public enum Unit { MMOL_L,MG_DL,UNKNOWN }
    public enum Quality { VALID,UNVERIFIED_SOURCE,INVALID,UNKNOWN }
    public enum Freshness { FRESH,STALE,UNKNOWN }
    public enum Disposition { INSERTED,DUPLICATE,CONFLICT }
    public record Source(String profile,String id,boolean verified) {
        public Source {text(profile);text(id);}
    }
    public record Raw(String eventId,BigDecimal value,Unit unit,Instant measured,String trend) {
        public Raw {text(eventId);Objects.requireNonNull(unit);Objects.requireNonNull(measured);if(trend!=null)text(trend);}
    }
    public record Key(String profile,String sourceId,String eventId) {}
    public record Reading(Key key,Raw raw,Instant received,BigDecimal normalizedMmolL,Quality quality,String normalizationVersion) {}
    public record Decision(Disposition disposition,Reading retained) {}
    private final Map<Key,Reading> accepted=new HashMap<>();
    private final Duration futureTolerance;
    public CgmIntake(Duration futureTolerance){
        if(futureTolerance==null||futureTolerance.isNegative())throw new IllegalArgumentException("Invalid tolerance");
        this.futureTolerance=futureTolerance;
    }
    private static void text(String s){
        if(s==null||s.isBlank()||s.length()>256)throw new IllegalArgumentException("Invalid text");
    }
    private static boolean format(BigDecimal n){return n.precision()<=32&&n.scale()>=-12&&n.scale()<=12;}
    public Reading normalize(Source source,Raw raw,Instant received){
        Objects.requireNonNull(source);Objects.requireNonNull(raw);Objects.requireNonNull(received);
        var key=new Key(source.profile(),source.id(),raw.eventId());
        Quality quality;BigDecimal normalized=null;
        if(raw.measured().isAfter(received.plus(futureTolerance)))quality=Quality.INVALID;
        else if(raw.value()!=null&&(!format(raw.value())||raw.value().signum()<=0))quality=Quality.INVALID;
        else if(raw.value()==null||raw.unit()==Unit.UNKNOWN)quality=Quality.UNKNOWN;
        else if(!source.verified())quality=Quality.UNVERIFIED_SOURCE;
        else {
            // Versioned engineering convention, pending source-adapter compatibility verification.
            normalized=raw.unit()==Unit.MMOL_L?raw.value():raw.value().divide(new BigDecimal("18.0"),MathContext.DECIMAL128);
            quality=Quality.VALID;
        }
        return new Reading(key,raw,received,normalized,quality,NORMALIZATION_VERSION);
    }
    private static boolean sameRaw(Raw a,Raw b){
        return a.eventId().equals(b.eventId())&&a.unit()==b.unit()&&a.measured().equals(b.measured())&&
            Objects.equals(a.trend(),b.trend())&&(a.value()==null?b.value()==null:b.value()!=null&&a.value().compareTo(b.value())==0);
    }
    public synchronized Decision accept(Source source,Raw raw,Instant received){
        Reading next=normalize(source,raw,received);
        Reading prior=accepted.get(next.key());
        if(prior!=null){
            boolean same=sameRaw(prior.raw(),raw)&&prior.quality()==next.quality();
            return new Decision(same?Disposition.DUPLICATE:Disposition.CONFLICT,prior);
        }
        accepted.put(next.key(),next);return new Decision(Disposition.INSERTED,next);
    }
    public static Freshness freshness(Reading r,Instant now,Duration maximumAge){
        Objects.requireNonNull(r);Objects.requireNonNull(now);
        if(maximumAge==null||maximumAge.isNegative()||maximumAge.isZero())throw new IllegalArgumentException("Invalid maximum age");
        if(r.quality()!=Quality.VALID||now.isBefore(r.raw().measured())||now.isBefore(r.received()))return Freshness.UNKNOWN;
        return Duration.between(r.raw().measured(),now).compareTo(maximumAge)>0?Freshness.STALE:Freshness.FRESH;
    }
    public synchronized List<Reading> snapshot(String profile){
        text(profile);
        return accepted.values().stream().filter(x->x.key().profile().equals(profile))
            .sorted(Comparator.comparing((Reading x)->x.raw().measured()).thenComparing(x->x.key().sourceId()).thenComparing(x->x.key().eventId())).toList();
    }
}
