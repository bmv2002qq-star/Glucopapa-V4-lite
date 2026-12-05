package org.glukopapa.v4.lite.contract;
import java.io.*;
import java.math.BigDecimal;
import java.nio.*;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Versioned canonical recordkeeping encoding. Not a signature or a medical validator. */
public final class FactCodec {
    private FactCodec() {}
    public enum Unit { G,ML }
    public enum InsulinClass { RAPID,BASAL }
    public record Nutrients(BigDecimal carbsG,BigDecimal proteinG,BigDecimal fatG,BigDecimal kcal) {
        public Nutrients { for(BigDecimal x:new BigDecimal[]{carbsG,proteinG,fatG,kcal}) decimal(x,false); }
    }
    public record MealLine(String rowId,String productId,String source,String version,Unit unit,BigDecimal portion,Nutrients nutrients) {
        public MealLine {
            id(rowId);id(productId);id(source);id(version);
            Objects.requireNonNull(unit);decimal(portion,true);Objects.requireNonNull(nutrients);
        }
    }
    public record Meal(List<MealLine> items,String planId) {
        public Meal {
            if(planId!=null)id(planId);
            items=List.copyOf(items);
            if(items.isEmpty()||items.size()>500)throw new IllegalArgumentException("Item count");
            Set<String> ids=new HashSet<>();
            for(MealLine x:items)if(!ids.add(x.rowId()))throw new IllegalArgumentException("Duplicate row");
            items=items.stream().sorted(Comparator.comparing(MealLine::rowId)).toList();
        }
        public Nutrients totals() {
            BigDecimal[] totals={BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO};
            for(MealLine x:items) {
                var n=x.nutrients();
                BigDecimal[] v={n.carbsG(),n.proteinG(),n.fatG(),n.kcal()};
                for(int j=0;j<4;j++)totals[j]=totals[j]==null||v[j]==null?null:totals[j].add(v[j]);
            }
            return new Nutrients(totals[0],totals[1],totals[2],totals[3]);
        }
    }
    public record Injection(String medicationId,InsulinClass insulinClass,BigDecimal recordedUnits,String mealFactId) {
        public Injection {
            id(medicationId);Objects.requireNonNull(insulinClass);decimal(recordedUnits,true);
            if(mealFactId!=null)id(mealFactId);
        }
    }
    private static byte[] utf8(String s) {
        try {
            ByteBuffer b=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(s));
            byte[] out=new byte[b.remaining()];b.get(out);return out;
        } catch(CharacterCodingException e){throw new IllegalArgumentException("Invalid Unicode",e);}
    }
    private static void id(String s) {
        if(s==null||s.isBlank()||s.length()>256)throw new IllegalArgumentException("Invalid ID");
        utf8(s);
    }
    private static String decimal(BigDecimal x,boolean positive) {
        if(x==null){if(positive)throw new IllegalArgumentException("Missing number");return null;}
        if(x.signum()<0||(positive&&x.signum()==0)||x.precision()>64||x.scale()>32||x.scale()< -32)
            throw new IllegalArgumentException("Invalid decimal format");
        return x.stripTrailingZeros().toPlainString();
    }
    private static void field(DataOutputStream out,String s)throws IOException {
        if(s==null){out.writeInt(-1);return;}
        byte[] b=utf8(s);out.writeInt(b.length);out.write(b);
    }
    private static String time(Instant t) {
        Objects.requireNonNull(t);
        String s=t.toString();
        if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T.*Z")||s.startsWith("0000"))
            throw new IllegalArgumentException("Invalid UTC");
        return s;
    }
    private interface Encoder {void write(DataOutputStream out)throws IOException;}
    private static String hash(String domain,Encoder encoder) {
        try {
            var bytes=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(bytes)){field(out,domain);encoder.write(out);}
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch(IOException|java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    public static String mealDigest(Meal m,Instant occurredAt) {
        Objects.requireNonNull(m);
        return hash("GP4:MEAL:1",out->{
            field(out,time(occurredAt));field(out,m.planId());out.writeInt(m.items().size());
            for(MealLine x:m.items()) {
                for(String v:new String[]{x.rowId(),x.productId(),x.source(),x.version(),x.unit().name(),
                    decimal(x.portion(),true),decimal(x.nutrients().carbsG(),false),decimal(x.nutrients().proteinG(),false),
                    decimal(x.nutrients().fatG(),false),decimal(x.nutrients().kcal(),false)})field(out,v);
            }
        });
    }
    public static String injectionDigest(Injection i,Instant occurredAt) {
        Objects.requireNonNull(i);
        return hash("GP4:INJECTION:1",out->{
            for(String x:new String[]{time(occurredAt),i.medicationId(),i.insulinClass().name(),
                decimal(i.recordedUnits(),true),i.mealFactId()})field(out,x);
        });
    }
    /** Operation digest binds exact request and confirmation to the canonical reported payload. */
    public static String confirmedDigest(FactIntent.Key k,FactIntent.Kind kind,String draftDigest,Instant occurred,Instant confirmed) {
        Objects.requireNonNull(k);Objects.requireNonNull(kind);
        if(draftDigest==null||!draftDigest.matches("[a-f0-9]{64}")||confirmed==null||occurred==null||confirmed.isBefore(occurred))
            throw new IllegalArgumentException("Invalid confirmation");
        if((kind==FactIntent.Kind.MEAL)!=k.owner().equals("M02"))throw new IllegalArgumentException("Kind scope");
        return hash("GP4:CONFIRMED:1",out->{
            id(k.profile());id(k.requestId());
            for(String x:new String[]{k.profile(),k.owner(),k.requestId(),Long.toString(k.epoch()),kind.name(),
                draftDigest,time(occurred),time(confirmed)})field(out,x);
        });
    }
}
