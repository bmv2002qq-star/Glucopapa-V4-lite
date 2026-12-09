package org.glukopapa.v4.lite.cgm;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
/** Independent read-only mapping of documented xDrip SGV response fields.
 * This class performs no HTTP request and cannot authenticate a loopback server.
 */
public final class XdripSgvAdapter {
    private XdripSgvAdapter(){}
    public static final String LOCAL_ENDPOINT="http://127.0.0.1:17580/sgv.json";
    public static final String SOURCE="xdrip-local-web-v1";
    public record Batch(List<CgmIntake.Reading> readings,boolean historyProven){
        public Batch {
            readings=List.copyOf(readings);
            if(historyProven)throw new IllegalArgumentException("Web response cannot prove history");
        }
    }
    private static BigDecimal number(Object v){
        if(v instanceof BigDecimal n)return n;
        if(v instanceof Integer||v instanceof Long||v instanceof java.math.BigInteger)return new BigDecimal(v.toString());
        throw new IllegalArgumentException("Expected exact JSON number");
    }
    private static String requiredText(Object v){
        if(!(v instanceof String s)||s.isBlank()||s.length()>256)throw new IllegalArgumentException("Missing or invalid text");
        return s;
    }
    private static Long optionalIsoTimestamp(Object value){
        if(value!=null){
            var date=requiredText(value);
            if(date.length()>48)throw new IllegalArgumentException("Oversized measurement time");
            try{return OffsetDateTime.parse(date.replaceFirst("([+-]\\d{2})(\\d{2})$","$1:$2")).toInstant().toEpochMilli();}
            catch(DateTimeParseException bad){throw new IllegalArgumentException("Invalid measurement time",bad);}
        }
        return null;
    }
    /** Match the old V2 single-row timestamp contract without changing the strict history parser. */
    static Batch decodeLatestV2(String profile,List<Map<String,?>> rows,Instant received,CgmIntake intake){
        if(rows==null||rows.size()>1)throw new IllegalArgumentException("Expected zero or one latest SGV row");
        if(rows.isEmpty())return new Batch(List.of(),false);
        var row=rows.get(0);
        if(row==null || row.containsKey("type")&&!"sgv".equals(row.get("type")))
            throw new IllegalArgumentException("Unexpected record type");
        var sgv=number(row.get("sgv"));
        if(sgv.scale()!=0 || sgv.compareTo(BigDecimal.valueOf(28))<0 || sgv.compareTo(BigDecimal.valueOf(540))>0)
            throw new IllegalArgumentException("Invalid SGV wire value");
        Long epoch=null;
        if(row.get("date")!=null){
            var numeric=number(row.get("date"));
            if(numeric.scale()!=0)throw new IllegalArgumentException("Non-integer measurement time");
            epoch=numeric.longValueExact();
        }
        Long iso=optionalIsoTimestamp(row.get("dateString"));
        if(epoch!=null && iso!=null && !epoch.equals(iso))throw new IllegalArgumentException("Conflicting measurement times");
        var stamp=epoch!=null?epoch:iso;
        if(stamp==null || stamp<946684800000L)throw new IllegalArgumentException("Missing or invalid measurement time");
        var ts=Instant.ofEpochMilli(stamp);
        var raw=new CgmIntake.Raw("local-web-"+stamp,sgv,CgmIntake.Unit.MG_DL,ts,null);
        var source=new CgmIntake.Source(profile,SOURCE,false);
        return new Batch(List.of(intake.normalize(source,raw,received)),false);
    }
    static final int V2_HISTORY_COUNT=288;
    private static final Duration HISTORY_WINDOW=Duration.ofHours(24);
    private static final Duration ANCHOR_RECEIPT_WINDOW=Duration.ofMinutes(1);
    private static final Instant FIRST=Instant.parse("2000-01-01T00:00:00Z");
    private static final Set<String> DIRECTIONS=Set.of("DoubleUp","SingleUp","FortyFiveUp","Flat","FortyFiveDown","SingleDown","DoubleDown");
    public enum HistoryState { NEEDS_ANCHOR,EMPTY,INVALID,ANCHOR_MISMATCH,CONFLICT,MATCHED_UNVERIFIED }

    /** Metadata from a separate candidate observation. A timestamp/value match does not authenticate HTTP. */
    public record HistoryAnchor(Instant measured,Instant received,BigDecimal originalMgDl) {}
    public record HistoryReview(HistoryState state,List<CgmIntake.Reading> readings){
        public HistoryReview {
            Objects.requireNonNull(state);readings=List.copyOf(readings);
            if(state!=HistoryState.MATCHED_UNVERIFIED&&!readings.isEmpty())
                throw new IllegalArgumentException("Refused history cannot return rows");
            if(readings.stream().anyMatch(x->x.quality()!=CgmIntake.Quality.UNVERIFIED_SOURCE||x.normalizedMmolL()!=null))
                throw new IllegalArgumentException("History review cannot confer source trust");
        }
        static HistoryReview refuse(HistoryState state){return new HistoryReview(state,List.of());}
        public boolean historyProven(){return false;}
    }
    static boolean validHistoryAnchor(HistoryAnchor a,Instant now){
        return a!=null&&now!=null&&a.measured()!=null&&a.received()!=null&&a.originalMgDl()!=null
            &&!a.measured().isBefore(FIRST)&&!a.measured().isBefore(now.minus(HISTORY_WINDOW))
            &&!a.measured().isAfter(a.received())&&!a.received().isAfter(now)
            &&Duration.between(a.received(),now).compareTo(ANCHOR_RECEIPT_WINDOW)<=0
            &&a.originalMgDl().compareTo(BigDecimal.valueOf(28))>=0&&a.originalMgDl().compareTo(BigDecimal.valueOf(540))<=0;
    }
    private record HistoryWire(int mgDl,String trend){}
    static HistoryReview reviewHistoryV2(String profile,List<Map<String,?>> rows,HistoryAnchor a,
                                         Instant now,CgmIntake intake){
        if(!validHistoryAnchor(a,now))return HistoryReview.refuse(HistoryState.NEEDS_ANCHOR);
        if(rows==null||rows.size()>V2_HISTORY_COUNT)return HistoryReview.refuse(HistoryState.INVALID);
        if(rows.isEmpty())return HistoryReview.refuse(HistoryState.EMPTY);
        try{
            var ordered=new TreeMap<Instant,HistoryWire>();
            int expected=a.originalMgDl().intValue();
            boolean matched=false;
            for(var row:rows){
                if(row==null || row.containsKey("type")&&!"sgv".equals(row.get("type")))
                    return HistoryReview.refuse(HistoryState.INVALID);
                var stamp=number(row.get("date"));var value=number(row.get("sgv"));
                if(stamp.scale()!=0||value.scale()!=0)return HistoryReview.refuse(HistoryState.INVALID);
                long epoch=stamp.longValueExact();
                Long iso=optionalIsoTimestamp(row.get("dateString"));
                if(iso!=null && iso!=epoch)return HistoryReview.refuse(HistoryState.INVALID);
                var ts=Instant.ofEpochMilli(epoch);int mgDl=value.intValueExact();
                if(ts.isBefore(FIRST)||ts.isAfter(now)||mgDl<27||mgDl>540)
                    return HistoryReview.refuse(HistoryState.INVALID);
                if(ts.equals(a.measured())){
                    if(mgDl!=expected)return HistoryReview.refuse(HistoryState.ANCHOR_MISMATCH);
                    matched=true;continue;
                }
                if(ts.isBefore(now.minus(HISTORY_WINDOW))||!ts.isBefore(a.measured())||mgDl==27)continue;
                Object trend=row.get("direction");
                var wire=new HistoryWire(mgDl,trend instanceof String s&&DIRECTIONS.contains(s)?s:null);
                var old=ordered.putIfAbsent(ts,wire);
                if(old!=null&&!old.equals(wire))return HistoryReview.refuse(HistoryState.CONFLICT);
            }
            if(!matched)return HistoryReview.refuse(HistoryState.ANCHOR_MISMATCH);
            var source=new CgmIntake.Source(profile,SOURCE,false);
            var output=new ArrayList<CgmIntake.Reading>();
            ordered.forEach((ts,w)->output.add(intake.normalize(source,
                new CgmIntake.Raw("local-web-"+ts.toEpochMilli(),BigDecimal.valueOf(w.mgDl()),
                    CgmIntake.Unit.MG_DL,ts,w.trend()),now)));
            return new HistoryReview(HistoryState.MATCHED_UNVERIFIED,output);
        }catch(IllegalArgumentException|ArithmeticException invalid){return HistoryReview.refuse(HistoryState.INVALID);}
    }
    public static Batch decode(String profile,List<Map<String,?>> rows,Instant received,CgmIntake intake){
        Objects.requireNonNull(received);Objects.requireNonNull(intake);
        if(rows==null||rows.size()>1000)throw new IllegalArgumentException("Invalid response size");
        var source=new CgmIntake.Source(profile,SOURCE,false);
        var output=new ArrayList<CgmIntake.Reading>();
        for(Map<String,?> row:rows){
            if(row==null||!"sgv".equals(row.get("type")))throw new IllegalArgumentException("Unexpected record type");
            String id=requiredText(row.get("_id"));
            long millis=number(row.get("date")).longValueExact();
            if(millis<=0)throw new IllegalArgumentException("Missing measurement timestamp");
            BigDecimal value=row.get("sgv")==null?null:number(row.get("sgv"));
            String direction=row.get("direction")==null?null:requiredText(row.get("direction"));
            // units_hint is only a display preference; SGV wire unit is mg/dL.
            // No value of any incoming trust/source field can make HTTP data verified.
            var raw=new CgmIntake.Raw(id,value,CgmIntake.Unit.MG_DL,Instant.ofEpochMilli(millis),direction);
            output.add(intake.normalize(source,raw,received));
        }
        return new Batch(output,false);
    }
}
