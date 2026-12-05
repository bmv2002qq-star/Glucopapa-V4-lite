package org.glukopapa.v4.lite.cgm;
import java.math.BigDecimal;
import java.time.Instant;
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
