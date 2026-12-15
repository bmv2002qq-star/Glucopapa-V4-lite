package org.glukopapa.v4.lite.working;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;

final class Program {
    // Distinct preview envelope: no compatibility with historical or experimental modules.
    static final int MAGIC=0x47503132, FORMAT=1, MODULE=0x504C414E, CAP=1;
    static final int CORE_API=1, BODY=32, SIG=256, LIMIT=1_000_000;
    enum Unit { GRAMS, MILLILITRES }
    record PlanFrame(long epoch,long revision,List<Unit> units) {
        PlanFrame {
            units=List.copyOf(units);
            if(epoch<0||revision<0||units.size()>100||(revision==0&&!units.isEmpty()))throw new IllegalArgumentException("LAB frame");
        }
    }
    record Stamp(long epoch,long revision,int moduleVersion,String moduleDigest) {}
    record Result(Stamp stamp,int value) {
        String label(){return "Сводка плана: условный результат = "+value;}
    }
    final int version;
    private final int code;
    private final String digest;
    private final byte[] signedBytes;
    byte[] signedBytes(){return signedBytes.clone();}
    private Program(int v,int code,String digest,byte[] bytes){this.version=v;this.code=code;this.digest=digest;this.signedBytes=bytes.clone();}
    static Program verify(byte[] candidate,PublicKey signer)throws IOException {
        if(candidate==null||candidate.length!=BODY+SIG)throw new IOException("LAB envelope length");
        byte[] bytes=candidate.clone();
        try {
            Signature sig=Signature.getInstance("SHA256withRSA");
            sig.initVerify(signer);sig.update(bytes,0,BODY);
            if(!sig.verify(bytes,BODY,SIG))throw new IOException("LAB untrusted signature");
            var b=ByteBuffer.wrap(bytes);
            if(b.getInt()!=MAGIC||b.getInt()!=FORMAT||b.getInt()!=MODULE)throw new IOException("LAB envelope format");
            int version=b.getInt(),min=b.getInt(),max=b.getInt(),cap=b.getInt(),code=b.getInt();
            if(version<1||min<1||min>CORE_API||max<CORE_API||cap!=CAP)throw new IOException("LAB contract");
            // Nonnegative monotone operations: upper bounds safely cover every allowed input.
            eval(code,100,100);
            return new Program(version,code,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),bytes);
        }catch(GeneralSecurityException|IllegalArgumentException invalid){throw new IOException("LAB verification refused",invalid);}
    }
    private static int eval(int code,int x,int y) {
        if((code>>>28)!=0||x<0||x>100||y<0||y>100)throw new IllegalArgumentException("LAB bounds");
        long[] stack=new long[7];int depth=0;boolean end=false;
        for(int i=0;i<7;i++) {
            int token=(code>>>(4*i))&15;
            if(token==0){end=true;continue;}
            if(end)throw new IllegalArgumentException("LAB trailing opcode");
            switch(token){
                case 1 -> stack[depth++]=x;
                case 2 -> stack[depth++]=y;
                case 3 -> stack[depth++]=2;
                case 4,5 -> {
                    if(depth<2)throw new IllegalArgumentException("LAB stack underflow");
                    long right=stack[--depth],left=stack[depth-1];
                    long value=token==4?left+right:left*right;
                    if(value>LIMIT)throw new IllegalArgumentException("LAB output bound");
                    stack[depth-1]=value;
                }
                default -> throw new IllegalArgumentException("LAB unsupported opcode");
            }
        }
        if(depth!=1)throw new IllegalArgumentException("LAB expression shape");
        return (int)stack[0];
    }
    Result run(PlanFrame frame){
        int x=0,y=0;for(var unit:frame.units){if(unit==Unit.GRAMS)x++;else y++;}
        return new Result(new Stamp(frame.epoch,frame.revision,version,digest),eval(code,x,y));
    }
    boolean current(Stamp stamp,long epoch,long revision){
        return stamp!=null&&stamp.epoch==epoch&&stamp.revision==revision&&stamp.moduleVersion==version&&digest.equals(stamp.moduleDigest);
    }
}
