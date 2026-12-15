package org.glukopapa.v4.lite.plate;

import java.io.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.util.*;

/** Preview-only portable contract. A direct line describes one whole portion, not grams or millilitres. */
public final class WholePortionPlan {
    private static final int V3=0x47505033;
    private static final BigDecimal MACRO_MAX=new BigDecimal("5000"), ENERGY_MAX=new BigDecimal("25000");
    private WholePortionPlan(){}
    public record WholePortion(int slot,String label,BigDecimal carbs,BigDecimal protein,BigDecimal fat,BigDecimal kcal){
        public WholePortion{
            if(slot<0||slot>=PlanTransfer.LIMIT||label==null||label.isBlank()||label.length()>120||
                label.codePoints().anyMatch(cp->Character.isISOControl(cp)||Character.getType(cp)==Character.FORMAT||
                    Character.getType(cp)==Character.SURROGATE))
                throw new IllegalArgumentException("Invalid direct portion");
            label=label.strip();
            validate(carbs,MACRO_MAX);validate(protein,MACRO_MAX);validate(fat,MACRO_MAX);validate(kcal,ENERGY_MAX);
            if(carbs==null&&protein==null&&fat==null&&kcal==null)throw new IllegalArgumentException("No declared value");
        }
    }
    public record Snapshot(PortablePlan.Snapshot legacy,List<WholePortion> portions){
        public Snapshot{
            Objects.requireNonNull(legacy);
            portions=List.copyOf(portions);
            int count=legacy.plan().rows().size()+portions.size();
            if(count>PlanTransfer.LIMIT||(!portions.isEmpty()&&legacy.plan().revision()<1))
                throw new IllegalArgumentException("Mixed draft capacity or revision");
            int previous=-1;
            for(var entry:portions){
                if(entry.slot()<=previous||entry.slot()>=count)throw new IllegalArgumentException("Invalid mixed row order");
                previous=entry.slot();
            }
        }
    }
    private static void validate(BigDecimal value,BigDecimal limit){
        if(value!=null&&(value.scale()<0||value.scale()>3||value.signum()<0||value.compareTo(limit)>0))
            throw new IllegalArgumentException("Decimal outside contract");
    }
    private static void writeValue(DataOutputStream out,BigDecimal value)throws IOException{
        out.writeUTF(value==null?"":value.toPlainString());
    }
    private static BigDecimal readValue(DataInputStream in)throws IOException{
        String value=in.readUTF();
        if(value.isEmpty())return null;
        if(!value.matches("(0|[1-9][0-9]{0,4})(\\.[0-9]{1,3})?"))throw new IOException("Invalid decimal field");
        return new BigDecimal(value);
    }
    public static byte[] encode(Snapshot snapshot)throws IOException{
        byte[] legacy=PortablePlan.encode(snapshot.legacy());
        if(snapshot.portions().isEmpty())return legacy;
        try(var buffer=new ByteArrayOutputStream();var out=new DataOutputStream(buffer)){
            out.writeInt(V3);out.writeInt(legacy.length);out.write(legacy);out.writeShort(snapshot.portions().size());
            for(var entry:snapshot.portions()){
                out.writeByte(entry.slot());out.writeUTF(entry.label());
                writeValue(out,entry.carbs());writeValue(out,entry.protein());writeValue(out,entry.fat());writeValue(out,entry.kcal());
            }
            if(buffer.size()>PlanTransfer.MAX_BYTES)throw new IOException("Mixed draft size");
            return buffer.toByteArray();
        }
    }
    public static Snapshot decode(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length<14||bytes.length>PlanTransfer.MAX_BYTES)throw new IOException("Mixed draft size");
        if(ByteBuffer.wrap(bytes).getInt()!=V3)return new Snapshot(PortablePlan.decode(bytes),List.of());
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))){
            in.readInt();int n=in.readInt();
            if(n<14||n>bytes.length-10)throw new IOException("Invalid embedded plan length");
            var legacy=PortablePlan.decode(in.readNBytes(n));
            int entries=in.readUnsignedShort();
            if(entries<1||entries+legacy.plan().rows().size()>PlanTransfer.LIMIT)throw new IOException("Invalid portion count");
            var result=new ArrayList<WholePortion>(entries);
            for(int i=0;i<entries;i++)result.add(new WholePortion(in.readUnsignedByte(),in.readUTF(),
                    readValue(in),readValue(in),readValue(in),readValue(in)));
            if(in.read()!=-1)throw new IOException("Trailing mixed draft data");
            var decoded=new Snapshot(legacy,result);
            if(!Arrays.equals(bytes,encode(decoded)))throw new IOException("Noncanonical mixed draft");
            return decoded;
        }catch(IllegalArgumentException invalid){throw new IOException("Invalid mixed draft",invalid);}
    }
}
