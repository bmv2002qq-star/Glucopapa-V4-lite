package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import java.time.Instant;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import org.glukopapa.v4.lite.wire.FactWire;
final class ReplacementIntentProof{
    static void check(boolean ok,String label){if(!ok)throw new IllegalStateException(label);}
    static String run(Context c,String mode,String factId){
        var intent=new VoidIntent(c);
        if(mode.equals("prepare")){
            var d=CorrectionDetailClient.read(c,factId,0,2).detail();
            check(d!=null&&d.snapshotRevision()==16,"Replacement base");
            var m=((FactWire.MealData)d.envelope().payload()).meal();
            var r=intent.prepareReplacement(d,new Meal(m),d.envelope().occurred().plusSeconds(1),Instant.parse("2026-01-01T00:07:00Z"));
            var restored=intent.pending();
            check(CorrectionCodec.digest(r).equals(CorrectionCodec.digest(restored)),"Canonical durable payload");
            check("NOT_AVAILABLE".equals(intent.exchange(true).status()),"Recovery must not send replacement");
            check(CorrectionDetailClient.read(c,factId,0,2).detail().snapshotRevision()==16,"Lookup did not write");
            try{
                intent.prepareReplacement(d,new Meal(m),d.envelope().occurred(),Instant.parse("2026-01-01T00:07:00Z"));
                throw new AssertionError("Second pending intent accepted");
            }catch(IllegalStateException expected){}
            return r.key().requestId();
        }
        var r=intent.pending();check(r!=null&&r.factId().equals(factId)&&r.state()==State.CONFIRMED,"Pending replacement survived restart");
        if(mode.equals("lostReceipt")){
            var receipt=CorrectionIpcProof.call(c,"replace-v1",VoidIntent.packet(r,false));
            check("COMMITTED".equals(receipt.getString("status"))&&receipt.getLong("revision")==17&&
                CorrectionCodec.digest(r).equals(receipt.getString("digest")),"Replacement receipt");
            check(intent.pending()!=null,"Receipt loss fixture");
        }else if(mode.equals("recover")){
            check("COMMITTED".equals(intent.exchange(true).status())&&intent.pending()==null,"Replacement reconciliation");
            var d=CorrectionDetailClient.read(c,factId,0,3).detail();
            check(d!=null&&d.snapshotRevision()==17&&d.envelope().occurred().equals(r.occurredAt())&&
                ((FactWire.MealData)d.envelope().payload()).meal().totals().proteinG()==null,"Preserved payload and timestamp");
        }else throw new IllegalArgumentException("Mode");
        return r.key().requestId();
    }
}
