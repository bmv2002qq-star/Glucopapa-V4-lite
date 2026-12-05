package org.glukopapa.v4.lite.wire;
import java.io.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.*;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;

/** Bounded binary transport for TEST fixture recording. Authentication is separate and mandatory. */
public final class FactWire {
    private FactWire(){}
    public static final int MAX_PACKET=131072;
    private static final int MAGIC=0x47503457,VERSION=1,MAX_TEXT=1024;
    private static final long MAX_REV=9007199254740991L;
    public sealed interface Payload permits MealData,InjectionData {}
    public record MealData(FactCodec.Meal meal,FactCodec.Nutrients declaredTotals) implements Payload {
        public MealData {Objects.requireNonNull(meal);Objects.requireNonNull(declaredTotals);}
    }
    public record InjectionData(FactCodec.Injection injection) implements Payload {
        public InjectionData {Objects.requireNonNull(injection);}
    }
    public sealed interface Request permits Submit,Lookup {}
    public record Submit(String requestId,String profile,long epoch,Instant occurred,Instant confirmed,Payload payload) implements Request {
        public Submit {id(requestId);id(profile);revision(epoch);utc(occurred);utc(confirmed);
            if(confirmed.isBefore(occurred))throw new IllegalArgumentException("Confirmation order");
            Objects.requireNonNull(payload);}
    }
    public record Lookup(String requestId,String profile,long epoch) implements Request {
        public Lookup {id(requestId);id(profile);revision(epoch);}
    }
    public sealed interface Response permits Committed,Error {}
    public record Committed(FactIntent.Receipt receipt,long revision) implements Response {
        public Committed {Objects.requireNonNull(receipt);FactWire.revision(revision);
            if(receipt.outcome()!=FactIntent.Outcome.COMMITTED||revision==0)throw new IllegalArgumentException("Not committed");}
    }
    public enum Code { DENIED,DISABLED,INCOMPATIBLE_API,INVALID_INPUT,CONFLICT,UNKNOWN_OUTCOME,NOT_AVAILABLE }
    public record Error(Code code) implements Response {public Error {Objects.requireNonNull(code);}}
    private static void revision(long n){if(n<0||n>MAX_REV)throw new IllegalArgumentException("Invalid revision");}
    private static void id(String s){if(s==null||s.isBlank()||s.length()>256)throw new IllegalArgumentException("Invalid ID");utf8(s);}
    private static byte[] utf8(String s){
        try{ByteBuffer b=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(s));
            byte[] x=new byte[b.remaining()];b.get(x);return x;}
        catch(CharacterCodingException e){throw new IllegalArgumentException("Invalid Unicode",e);}
    }
    private static String utc(Instant i){
        String t=Objects.requireNonNull(i).toString();
        if(!t.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T.*Z")||t.startsWith("0000"))throw new IllegalArgumentException("Invalid UTC");
        return t;
    }
    private static String number(BigDecimal n){
        if(n==null)return null;
        if(n.signum()<0||n.precision()>64||n.scale()>32||n.scale()< -32)throw new IllegalArgumentException("Invalid number");
        return n.stripTrailingZeros().toPlainString();
    }
    private static void text(DataOutputStream o,String s)throws IOException{
        if(s==null){o.writeInt(-1);return;}
        byte[] b=utf8(s);if(b.length>MAX_TEXT)throw new IllegalArgumentException("Text limit");
        o.writeInt(b.length);o.write(b);
    }
    private static String text(DataInputStream in)throws IOException{
        int n=in.readInt();if(n==-1)return null;
        if(n<0||n>MAX_TEXT||n>in.available())throw new IOException("Invalid field length");
        byte[] b=in.readNBytes(n);
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();
    }
    private static String required(DataInputStream in)throws IOException{
        String s=text(in);if(s==null)throw new IOException("Missing field");return s;
    }
    private static BigDecimal decimal(DataInputStream in)throws IOException{
        String s=text(in);if(s==null)return null;
        if(s.length()>100||!s.matches("[0-9]+(?:\\.[0-9]+)?"))throw new IOException("Noncanonical decimal");
        BigDecimal n=new BigDecimal(s);
        if(!s.equals(number(n)))throw new IOException("Noncanonical decimal");
        return n;
    }
    private static Instant instant(DataInputStream in)throws IOException{
        String s=required(in);Instant i=Instant.parse(s);
        if(!s.equals(utc(i)))throw new IOException("Noncanonical UTC");
        return i;
    }
    private static void nutrients(DataOutputStream o,FactCodec.Nutrients n)throws IOException{
        for(BigDecimal x:new BigDecimal[]{n.carbsG(),n.proteinG(),n.fatG(),n.kcal()})text(o,number(x));
    }
    private static FactCodec.Nutrients nutrients(DataInputStream in)throws IOException{
        return new FactCodec.Nutrients(decimal(in),decimal(in),decimal(in),decimal(in));
    }
    private static void meal(DataOutputStream o,MealData data)throws IOException{
        var m=data.meal();text(o,m.planId());o.writeInt(m.items().size());
        for(var x:m.items()){
            for(String s:new String[]{x.rowId(),x.productId(),x.source(),x.version(),x.unit().name(),number(x.portion())})text(o,s);
            nutrients(o,x.nutrients());
        }
        nutrients(o,data.declaredTotals());
    }
    private static MealData meal(DataInputStream in)throws IOException{
        String plan=text(in);int n=in.readInt();if(n<1||n>500)throw new IOException("Item count");
        var rows=new ArrayList<FactCodec.MealLine>(n);
        for(int j=0;j<n;j++)rows.add(new FactCodec.MealLine(required(in),required(in),required(in),required(in),
            FactCodec.Unit.valueOf(required(in)),decimal(in),nutrients(in)));
        return new MealData(new FactCodec.Meal(rows,plan),nutrients(in));
    }
    private static void injection(DataOutputStream o,InjectionData data)throws IOException{
        var i=data.injection();text(o,i.medicationId());text(o,i.insulinClass().name());text(o,number(i.recordedUnits()));text(o,i.mealFactId());
    }
    private static InjectionData injection(DataInputStream in)throws IOException{
        return new InjectionData(new FactCodec.Injection(required(in),FactCodec.InsulinClass.valueOf(required(in)),decimal(in),text(in)));
    }
    private interface Writer {void write(DataOutputStream o)throws IOException;}
    private static byte[] packet(int tag,Writer writer){
        try{
            var b=new ByteArrayOutputStream();
            try(var o=new DataOutputStream(b)){o.writeInt(MAGIC);o.writeInt(VERSION);o.writeByte(tag);writer.write(o);}
            if(b.size()>MAX_PACKET)throw new IllegalArgumentException("Packet limit");
            return b.toByteArray();
        }catch(IOException e){throw new IllegalStateException(e);}
    }
    private static DataInputStream open(byte[] b)throws IOException{
        if(b==null||b.length<9||b.length>MAX_PACKET)throw new IOException("Packet limit");
        var in=new DataInputStream(new ByteArrayInputStream(b));
        if(in.readInt()!=MAGIC||in.readInt()!=VERSION)throw new IOException("Unknown wire version");
        return in;
    }
    private static void end(DataInputStream in)throws IOException{if(in.read()!=-1)throw new IOException("Trailing data");}
    public static byte[] encodeRequest(Request r){
        if(r instanceof Submit s)return packet(1,o->{
            text(o,s.requestId());text(o,s.profile());o.writeLong(s.epoch());text(o,utc(s.occurred()));text(o,utc(s.confirmed()));
            if(s.payload() instanceof MealData m){o.writeByte(1);meal(o,m);}
            else if(s.payload() instanceof InjectionData i){o.writeByte(2);injection(o,i);}
            else throw new IllegalArgumentException("Unknown payload");
        });
        if(r instanceof Lookup l)return packet(2,o->{text(o,l.requestId());text(o,l.profile());o.writeLong(l.epoch());});
        throw new IllegalArgumentException("Unknown request");
    }
    public static Request decodeRequest(byte[] bytes){
        try(var in=open(bytes)){
            int tag=in.readUnsignedByte();
            String request=required(in),profile=required(in);long epoch=in.readLong();
            Request r;
            if(tag==1){
                Instant occurred=instant(in),confirmed=instant(in);
                Payload p=switch(in.readUnsignedByte()){case 1->meal(in);case 2->injection(in);default->throw new IOException("Unknown payload");};
                r=new Submit(request,profile,epoch,occurred,confirmed,p);
            }else if(tag==2)r=new Lookup(request,profile,epoch);
            else throw new IOException("Not a request");
            end(in);return r;
        }catch(IOException|RuntimeException e){throw new IllegalArgumentException("Invalid request packet",e);}
    }
    public static byte[] encodeResponse(Response r){
        if(r instanceof Error e)return packet(4,o->text(o,e.code().name()));
        if(r instanceof Committed c)return packet(3,o->{
            var x=c.receipt();var k=x.key();text(o,k.requestId());text(o,k.profile());text(o,k.owner());o.writeLong(k.epoch());
            text(o,x.digest());text(o,x.factId());o.writeLong(x.version());o.writeLong(c.revision());
        });
        throw new IllegalArgumentException("Unknown response");
    }
    public static Response decodeResponse(byte[] bytes){
        try(var in=open(bytes)){
            Response r=switch(in.readUnsignedByte()){
                case 3->{
                    String request=required(in),profile=required(in),owner=required(in);long epoch=in.readLong();
                    var k=new FactIntent.Key(profile,owner,request,epoch);
                    yield new Committed(new FactIntent.Receipt(k,required(in),FactIntent.Outcome.COMMITTED,required(in),in.readLong()),in.readLong());
                }
                case 4->new Error(Code.valueOf(required(in)));
                default->throw new IOException("Not a response");
            };
            end(in);return r;
        }catch(IOException|RuntimeException e){throw new IllegalArgumentException("Invalid response packet",e);}
    }
}
