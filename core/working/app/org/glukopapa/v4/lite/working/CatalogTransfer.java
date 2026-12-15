package org.glukopapa.v4.lite.plate;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.*;
import java.util.*;

import static org.glukopapa.v4.lite.plate.ManualCatalog.*;
import static org.glukopapa.v4.lite.plate.PortionLedger.Unit;

/** Owner-selected catalog snapshot, no profile IDs, journal data, drafts or authorization.
 * Digest is accidental-corruption detection, not authentication.
 */
public final class CatalogTransfer {
    static final int MAX_BYTES=2*1024*1024, MAX_HEADS=2000, MAX_VERSIONS=8000;
    private static final int MAGIC=0x47504331, DIGEST=32;

    public record Row(String id,long revision,ManualEntry entry) {
        public Row {
            var v=materializeVersion("portable",id,revision,entry);
            var nutrients=v.product().per100();
            entry=new ManualEntry(v.displayName(),v.declaredSource(),v.product().basis(),
                number(nutrients.carbsG()),number(nutrients.proteinG()),number(nutrients.fatG()),number(nutrients.kcal()));
        }
    }
    public record Head(String id,long revision,boolean hidden) {}
    public record Snapshot(List<Row> rows,List<Head> heads) {
        public Snapshot {
            rows=List.copyOf(rows);heads=List.copyOf(heads);
            if(rows.size()>MAX_VERSIONS || heads.size()>MAX_HEADS)throw new IllegalArgumentException("Transfer exceeds row limit");
            var byId=new HashMap<String,Long>();
            for(Row r:rows) {
                long expected=1+byId.getOrDefault(r.id(),0L);
                if(r.revision()!=expected)throw new IllegalArgumentException("Duplicate or missing revision");
                byId.put(r.id(),r.revision());
            }
            for(Head h:heads) {
                Long last=byId.remove(h.id());
                if(last==null||last!=h.revision())throw new IllegalArgumentException("Unknown or outdated head");
            }
            if(!byId.isEmpty())throw new IllegalArgumentException("Missing product head");
        }
    }

    private static String number(java.math.BigDecimal n){return n==null?null:n.toPlainString();}
    private static byte[] sha(byte[] data) {
        try{return MessageDigest.getInstance("SHA-256").digest(data);}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static final class Limited extends OutputStream {
        private final ByteArrayOutputStream buf=new ByteArrayOutputStream();
        @Override public void write(int b)throws IOException {
            if(buf.size()>=MAX_BYTES-DIGEST)throw new IOException("Archive size limit");
            buf.write(b);
        }
        @Override public void write(byte[] b,int off,int len)throws IOException {
            if(len>MAX_BYTES-DIGEST-buf.size())throw new IOException("Archive size limit");
            buf.write(b,off,len);
        }
        byte[] bytes(){return buf.toByteArray();}
    }
    private static void put(DataOutputStream out,String v,int max)throws IOException {
        if(v==null){out.writeShort(0xffff);return;}
        byte[] b=v.getBytes(StandardCharsets.UTF_8);
        if(b.length>max)throw new IOException("Text size limit");
        out.writeShort(b.length);out.write(b);
    }
    private static String get(DataInputStream in,int max,boolean nullable)throws IOException {
        int n=in.readUnsignedShort();
        if(n==0xffff&&nullable)return null;
        if(n>max)throw new IOException("Text size limit");
        byte[] b=in.readNBytes(n);
        if(b.length!=n)throw new EOFException("Short text");
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
    }
    public static byte[] encode(Snapshot source) throws IOException {
        var rows=source.rows().stream().sorted(Comparator.comparing(Row::id).thenComparingLong(Row::revision)).toList();
        var heads=source.heads().stream().sorted(Comparator.comparing(Head::id)).toList();
        var buffer=new Limited();
        try(var o=new DataOutputStream(buffer)) {
            o.writeInt(MAGIC);o.writeInt(rows.size());o.writeInt(heads.size());
            for(var r:rows) {
                put(o,r.id(),100);o.writeLong(r.revision());
                var e=r.entry();put(o,e.displayName(),480);put(o,e.declaredSource(),920);
                o.writeByte(e.basis()==Unit.G?1:2);
                put(o,e.carbs(),15);put(o,e.protein(),15);put(o,e.fat(),15);put(o,e.kcal(),15);
            }
            for(var h:heads){put(o,h.id(),100);o.writeLong(h.revision());o.writeByte(h.hidden()?1:0);}
        }
        var bytes=buffer.bytes();
        return ByteBuffer.allocate(bytes.length+DIGEST).put(bytes).put(sha(bytes)).array();
    }
    public static Snapshot decode(byte[] file)throws IOException {
        if(file==null||file.length<12+DIGEST||file.length>MAX_BYTES)throw new IOException("Invalid archive length");
        byte[] data=Arrays.copyOf(file,file.length-DIGEST);
        if(!MessageDigest.isEqual(sha(data),Arrays.copyOfRange(file,data.length,file.length)))throw new IOException("Checksum mismatch");
        try(var in=new DataInputStream(new ByteArrayInputStream(data))) {
            if(in.readInt()!=MAGIC)throw new IOException("Unsupported archive version");
            int count=in.readInt(),hCount=in.readInt();
            if(count<0||count>MAX_VERSIONS||hCount<0||hCount>MAX_HEADS)throw new IOException("Archive count limit");
            var rows=new ArrayList<Row>(count);var heads=new ArrayList<Head>(hCount);
            for(int j=0;j<count;j++){
                var id=get(in,100,false);long rev=in.readLong();
                var name=get(in,480,false);var source=get(in,920,false);int basis=in.readUnsignedByte();
                if(basis<1||basis>2)throw new IOException("Unknown unit");
                rows.add(new Row(id,rev,new ManualEntry(name,source,basis==1?Unit.G:Unit.ML,
                    get(in,15,true),get(in,15,true),get(in,15,true),get(in,15,true))));
            }
            for(int j=0;j<hCount;j++){
                var id=get(in,100,false);long rev=in.readLong();int hidden=in.readUnsignedByte();
                if(hidden>1)throw new IOException("Unknown visibility");
                heads.add(new Head(id,rev,hidden==1));
            }
            if(in.read()!=-1)throw new IOException("Unexpected archive suffix");
            var snapshot=new Snapshot(rows,heads);
            if(!Arrays.equals(file,encode(snapshot)))throw new IOException("Noncanonical archive");
            return snapshot;
        }catch(IllegalArgumentException|IllegalStateException invalid){throw new IOException("Invalid catalog data",invalid);}
    }
}
