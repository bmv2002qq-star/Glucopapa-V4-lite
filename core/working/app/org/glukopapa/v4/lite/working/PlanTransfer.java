package org.glukopapa.v4.lite.plate;

import java.io.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Planning-only transport body. No journal, profile ID, record authority or receipts. */
public final class PlanTransfer {
    public static final int LIMIT=100, MAX_BYTES=64*1024;
    private static final int KIND=0x47505031;
    private static final long MAX_REV=9_007_199_254_740_991L;
    public record Row(String label,PortionLedger.Unit unit,BigDecimal quantity) {
        public Row {
            if(label==null || label.isBlank() || label.length()>120 ||
               label.codePoints().anyMatch(cp->Character.isISOControl(cp)||Character.getType(cp)==Character.FORMAT) ||
               unit==null || quantity==null || quantity.signum()<=0 || quantity.scale()>3 ||
               quantity.compareTo(new BigDecimal("1000000"))>0)throw new IllegalArgumentException("Invalid intended portion");
            label=label.strip();
            if(quantity.scale()<0)quantity=quantity.setScale(0);
        }
    }
    public record Snapshot(long revision,List<Row> rows) {
        public Snapshot {
            rows=List.copyOf(rows);
            if(revision<0||revision>MAX_REV||rows.size()>LIMIT||(revision==0&&!rows.isEmpty()))
                throw new IllegalArgumentException("Invalid plan snapshot");
        }
        public boolean absent(){return revision==0;}
    }
    private static void field(DataOutputStream o,String value,int max)throws IOException {
        var enc=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT);
        ByteBuffer bytes=enc.encode(java.nio.CharBuffer.wrap(value));
        int n=bytes.remaining();
        if(n<1||n>max)throw new IOException("Plan field length");
        o.writeShort(n);
        byte[] b=new byte[n];bytes.get(b);o.write(b);
    }
    private static String field(DataInputStream in,int max)throws IOException {
        int n=in.readUnsignedShort();
        if(n<1||n>max)throw new IOException("Plan field length");
        byte[] b=in.readNBytes(n);
        if(b.length!=n)throw new EOFException("Truncated plan");
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
    }
    public static byte[] encode(Snapshot plan)throws IOException {
        try(var p=new ByteArrayOutputStream();var out=new DataOutputStream(p)){
            out.writeInt(KIND);out.writeLong(plan.revision());out.writeShort(plan.rows().size());
            for(Row item:plan.rows()){
                field(out,item.label(),480);
                out.writeByte(item.unit()==PortionLedger.Unit.G?1:2);
                field(out,item.quantity().toPlainString(),11);
            }
            out.flush();
            if(p.size()>MAX_BYTES)throw new IOException("Plan file size");
            return p.toByteArray();
        }
    }
    public static Snapshot decode(byte[] payload)throws IOException{
        if(payload==null||payload.length<14||payload.length>MAX_BYTES)throw new IOException("Plan file size");
        try(var in=new DataInputStream(new ByteArrayInputStream(payload))){
            if(in.readInt()!=KIND)throw new IOException("Not a supported plan payload");
            long rev=in.readLong();int count=in.readUnsignedShort();
            if(count>LIMIT)throw new IOException("Plan row limit");
            var rows=new ArrayList<Row>(count);
            for(int i=0;i<count;i++){
                var label=field(in,480);int unit=in.readUnsignedByte();var quantity=field(in,11);
                if(unit<1||unit>2||!quantity.matches("[0-9]{1,7}(?:\\.[0-9]{1,3})?"))throw new IOException("Invalid plan field");
                rows.add(new Row(label,unit==1?PortionLedger.Unit.G:PortionLedger.Unit.ML,new BigDecimal(quantity)));
            }
            if(in.read()!=-1)throw new IOException("Extra plan bytes");
            var result=new Snapshot(rev,rows);
            if(!Arrays.equals(payload,encode(result)))throw new IOException("Noncanonical plan payload");
            return result;
        }catch(IllegalArgumentException invalid){throw new IOException("Invalid plan",invalid);}
    }
}
