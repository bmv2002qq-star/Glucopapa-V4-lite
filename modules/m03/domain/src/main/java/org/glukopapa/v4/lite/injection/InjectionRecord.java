package org.glukopapa.v4.lite.injection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.glukopapa.v4.lite.contract.FactIntent;

/** Format of an already performed, user-reported injection. No recommendations, pen configuration, dose calculator or actuator. */
public final class InjectionRecord {
    private InjectionRecord() {}
    public enum InsulinClass { RAPID,BASAL }
    public record Reported(String medicationId,InsulinClass insulinClass,BigDecimal recordedUnits,
                           Instant occurredAt,String explicitMealFactId) {
        public Reported {
            id(medicationId); Objects.requireNonNull(insulinClass); Objects.requireNonNull(recordedUnits);
            Objects.requireNonNull(occurredAt);
            if(recordedUnits.signum()<=0 || recordedUnits.precision()>32 || recordedUnits.scale()>16 || recordedUnits.scale()< -16)
                throw new IllegalArgumentException("Invalid recorded number format");
            if(explicitMealFactId!=null) id(explicitMealFactId);
            recordedUnits=recordedUnits.stripTrailingZeros();
        }
    }
    private static void id(String x) {
        if(x==null||x.isBlank()||x.length()>256) throw new IllegalArgumentException("Invalid identifier");
    }
    /** Stable length-prefixed digest of immutable reported fields; equality is not clinical validation. */
    public static String digest(Reported value) {
        Objects.requireNonNull(value);
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(DataOutputStream out=new DataOutputStream(bytes)) {
                out.writeInt(1);
                for(String x:new String[]{value.medicationId(),value.insulinClass().name(),value.recordedUnits().toPlainString(),value.occurredAt().toString(),value.explicitMealFactId()}) {
                    if(x==null) { out.writeInt(-1); continue; }
                    byte[] raw=x.getBytes(StandardCharsets.UTF_8);
                    out.writeInt(raw.length);out.write(raw);
                }
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch(Exception e) { throw new IllegalStateException(e); }
    }
    public static FactIntent.Intent draft(FactIntent.Key key,Reported report) {
        return FactIntent.draft(key,FactIntent.Kind.INJECTION,digest(report),report.occurredAt());
    }
}
