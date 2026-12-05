package org.glukopapa.v4.lite.correction;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;

/** Independent correction contract. Not authorization, a database mutation, or clinical logic. */
public final class CorrectionCodec {
    private CorrectionCodec(){}
    private static final long MAX=9007199254740991L;
    public enum Actor { M01,M02,M03 }
    public enum State { CONFIRMED,VOIDED }
    public record Key(String profile,Actor actor,String requestId,long epoch){
        public Key{id(profile);id(requestId);Objects.requireNonNull(actor);if(epoch<0||epoch>MAX)throw new IllegalArgumentException("Epoch");}
    }
    public sealed interface Replacement permits Meal,Injection{}
    public record Meal(FactCodec.Meal payload) implements Replacement{public Meal{Objects.requireNonNull(payload);}}
    public record Injection(FactCodec.Injection payload) implements Replacement{public Injection{Objects.requireNonNull(payload);}}
    public record Request(Key key,String factId,Actor owner,Kind kind,long expectedVersion,State state,
                          Instant confirmedAt,Instant occurredAt,Replacement replacement){
        public Request{
            Objects.requireNonNull(key);id(factId);scope(key,owner,kind);
            Objects.requireNonNull(state);utc(confirmedAt);
            if(expectedVersion<1||expectedVersion>=MAX)throw new IllegalArgumentException("Version");
            if(state==State.VOIDED){
                if(occurredAt!=null||replacement!=null)throw new IllegalArgumentException("VOID retains previous payload");
            }else{
                utc(occurredAt);
                if(confirmedAt.isBefore(occurredAt)||(kind==Kind.MEAL&&!(replacement instanceof Meal))||
                    (kind==Kind.INJECTION&&!(replacement instanceof Injection)))throw new IllegalArgumentException("Replacement mismatch");
            }
        }
    }
    public record Receipt(Key key,String factId,Actor owner,Kind kind,long previousVersion,long version,
                          State state,long revision,String operationDigest){
        public Receipt{
            Objects.requireNonNull(key);id(factId);scope(key,owner,kind);Objects.requireNonNull(state);
            if(previousVersion<1||previousVersion>=MAX||version!=previousVersion+1||revision<1||revision>MAX||
               operationDigest==null||!operationDigest.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Invalid receipt");
        }
    }
    private static void scope(Key k,Actor owner,Kind kind){
        Objects.requireNonNull(kind);Objects.requireNonNull(owner);
        if(owner!=(kind==Kind.MEAL?Actor.M02:Actor.M03)||(k.actor()!=Actor.M01&&k.actor()!=owner))
            throw new IllegalArgumentException("Actor/owner/kind mismatch");
    }
    private static byte[] utf8(String s){
        try{ByteBuffer b=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(s));byte[] out=new byte[b.remaining()];b.get(out);return out;}
        catch(CharacterCodingException e){throw new IllegalArgumentException("Unicode",e);}
    }
    private static void id(String s){if(s==null||s.isBlank()||s.length()>256)throw new IllegalArgumentException("ID");utf8(s);}
    private static String utc(Instant i){
        String s=Objects.requireNonNull(i).toString();
        if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T.*Z")||s.startsWith("0000"))throw new IllegalArgumentException("UTC");
        return s;
    }
    private static void field(DataOutputStream d,String v)throws IOException{
        if(v==null){d.writeInt(-1);return;}
        byte[] b=utf8(v);d.writeInt(b.length);d.write(b);
    }
    public static String digest(Request r){
        Objects.requireNonNull(r);
        String payload=null;
        if(r.replacement() instanceof Meal m)payload=FactCodec.mealDigest(m.payload(),r.occurredAt());
        if(r.replacement() instanceof Injection i)payload=FactCodec.injectionDigest(i.payload(),r.occurredAt());
        try{
            var bytes=new ByteArrayOutputStream();
            try(var d=new DataOutputStream(bytes)){
                for(String s:new String[]{"GP4:CORRECTION:1",r.key().profile(),r.key().actor().name(),r.key().requestId(),
                    Long.toString(r.key().epoch()),r.factId(),r.owner().name(),r.kind().name(),Long.toString(r.expectedVersion()),
                    r.state().name(),utc(r.confirmedAt()),r.occurredAt()==null?null:utc(r.occurredAt()),payload})field(d,s);
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        }catch(IOException|java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    /** A matching receipt confirms only the recorded correction operation, not a treatment action. */
    public static boolean matches(Request request,Receipt receipt,long currentEpoch){
        return request!=null&&receipt!=null&&currentEpoch==request.key().epoch()&&
            request.key().equals(receipt.key())&&request.factId().equals(receipt.factId())&&
            request.owner()==receipt.owner()&&request.kind()==receipt.kind()&&request.expectedVersion()==receipt.previousVersion()&&
            receipt.version()==request.expectedVersion()+1&&request.state()==receipt.state()&&digest(request).equals(receipt.operationDigest());
    }
}
