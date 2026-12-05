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
    /** Shared canonical payload encoding. */
    public static String digest(Reported value) {
        return org.glukopapa.v4.lite.contract.FactCodec.injectionDigest(
            new org.glukopapa.v4.lite.contract.FactCodec.Injection(value.medicationId(),
                org.glukopapa.v4.lite.contract.FactCodec.InsulinClass.valueOf(value.insulinClass().name()),
                value.recordedUnits(),value.explicitMealFactId()),value.occurredAt());
    }
    public static FactIntent.Intent draft(FactIntent.Key key,Reported report) {
        return FactIntent.draft(key,FactIntent.Kind.INJECTION,digest(report),report.occurredAt());
    }
}
