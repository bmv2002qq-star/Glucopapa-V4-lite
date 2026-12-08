package org.glukopapa.v4.lite.cgm;
import java.math.BigDecimal;
import java.time.Instant;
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
        Long iso=null;
        if(row.get("dateString")!=null){
            var date=requiredText(row.get("dateString"));
            if(date.length()>48)throw new IllegalArgumentException("Oversized measurement time");
            try{iso=OffsetDateTime.parse(date.replaceFirst("([+-]\\d{2})(\\d{2})$","$1:$2")).toInstant().toEpochMilli();}
            catch(DateTimeParseException bad){throw new IllegalArgumentException("Invalid measurement time",bad);}
        }
        if(epoch!=null && iso!=null && !epoch.equals(iso))throw new IllegalArgumentException("Conflicting measurement times");
        var stamp=epoch!=null?epoch:iso;
        if(stamp==null || stamp<946684800000L)throw new IllegalArgumentException("Missing or invalid measurement time");
        var ts=Instant.ofEpochMilli(stamp);
        var raw=new CgmIntake.Raw("local-web-"+stamp,sgv,CgmIntake.Unit.MG_DL,ts,null);
        var source=new CgmIntake.Source(profile,SOURCE,false);
        return new Batch(List.of(intake.normalize(source,raw,received)),false);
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
