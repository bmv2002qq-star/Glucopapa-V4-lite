package org.glukopapa.v4.lite.plate;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Archived provenance only. A file never grants access to, or identifies, a local catalog row. */
public final class PortablePlan {
    private static final int V1=0x47505031, V2=0x47505032;
    private PortablePlan() {}

    public record ArchivedOrigin(int row, String originalId, long originalRevision, String declaredSource) {
        public ArchivedOrigin {
            if(row<0 || row>=PlanTransfer.LIMIT || originalId==null ||
                    !originalId.matches("[A-Za-z0-9_-]{1,100}") || originalRevision<1 ||
                    originalRevision>9_007_199_254_740_991L || declaredSource==null ||
                    declaredSource.isBlank() || declaredSource.length()>230 ||
                    declaredSource.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))
                throw new IllegalArgumentException("Invalid archived origin");
            declaredSource=declaredSource.strip();
        }
    }

    public record Snapshot(PlanTransfer.Snapshot plan, List<ArchivedOrigin> archivedOrigins) {
        public Snapshot {
            Objects.requireNonNull(plan);
            archivedOrigins=List.copyOf(archivedOrigins);
            int latest=-1;
            for(var origin:archivedOrigins){
                if(origin.row()<=latest || origin.row()>=plan.rows().size())
                    throw new IllegalArgumentException("Invalid origin order or row");
                latest=origin.row();
            }
        }
    }

    private static void writeField(DataOutputStream out,String s,int limit)throws IOException{
        var bytes=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(s));
        int n=bytes.remaining();
        if(n==0||n>limit)throw new IOException("Archived origin field length");
        byte[] copy=new byte[n];bytes.get(copy);out.writeShort(n);out.write(copy);
    }

    private static String readField(DataInputStream in,int limit)throws IOException{
        int n=in.readUnsignedShort();
        if(n<1||n>limit)throw new IOException("Archived origin field length");
        byte[] bytes=in.readNBytes(n);
        if(bytes.length!=n)throw new EOFException("Truncated origin");
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    public static byte[] encode(Snapshot data)throws IOException{
        byte[] original=PlanTransfer.encode(data.plan());
        if(data.archivedOrigins().isEmpty())return original;
        try(var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes)){
            out.writeInt(V2);out.writeInt(original.length);out.write(original);
            out.writeShort(data.archivedOrigins().size());
            for(var origin:data.archivedOrigins()){
                out.writeByte(origin.row());
                writeField(out,origin.originalId(),100);
                out.writeLong(origin.originalRevision());
                writeField(out,origin.declaredSource(),920);
            }
            if(bytes.size()>PlanTransfer.MAX_BYTES)throw new IOException("Portable plan size");
            return bytes.toByteArray();
        }
    }

    public static Snapshot decode(byte[] body)throws IOException{
        if(body==null||body.length<14||body.length>PlanTransfer.MAX_BYTES)throw new IOException("Portable plan size");
        try(var in=new DataInputStream(new ByteArrayInputStream(body))){
            int kind=in.readInt();
            if(kind==V1)return new Snapshot(PlanTransfer.decode(body),List.of());
            if(kind!=V2)throw new IOException("Unsupported portable plan");
            int size=in.readInt();
            if(size<14||size>body.length-10)throw new IOException("Embedded plan size");
            var plan=PlanTransfer.decode(in.readNBytes(size));
            int count=in.readUnsignedShort();
            if(count<1||count>plan.rows().size())throw new IOException("Origin count");
            var origins=new ArrayList<ArchivedOrigin>(count);
            for(int i=0;i<count;i++){
                int row=in.readUnsignedByte();String id=readField(in,100);long revision=in.readLong();
                origins.add(new ArchivedOrigin(row,id,revision,readField(in,920)));
            }
            if(in.read()!=-1)throw new IOException("Extra portable plan bytes");
            var result=new Snapshot(plan,origins);
            if(!Arrays.equals(body,encode(result)))throw new IOException("Noncanonical portable plan");
            return result;
        }catch(IllegalArgumentException invalid){throw new IOException("Invalid portable plan",invalid);}
    }
}
