package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.wire.FactWire;
import org.glukopapa.v4.lite.journal.JournalReport.Period;
final class ReplacementIpcProof{
    static void check(boolean ok,String label){if(!ok)throw new IllegalStateException(label);}
    static Bundle command(CorrectionDetailClient.Detail d,String request,FactWire.Payload payload){
        var b=new Bundle();b.putString("requestId",request);b.putLong("epoch",d.epoch());b.putString("factId",d.factId());
        b.putString("owner",d.owner().name());b.putString("kind",d.kind().name());b.putLong("expectedVersion",d.version());
        b.putByteArray("packet",FactWire.encodeRequest(new FactWire.Submit(request,d.profile(),d.epoch(),d.envelope().occurred(),
            Instant.parse("2026-01-01T00:06:00Z"),payload)));return b;
    }
    static void verifyReceipt(Bundle r,CorrectionDetailClient.Detail d,String request,Replacement p,long revision){
        var key=new Key(d.profile(),Actor.M01,request,d.epoch());
        var expected=new Request(key,d.factId(),d.owner(),d.kind(),d.version(),State.CONFIRMED,
            Instant.parse("2026-01-01T00:06:00Z"),d.envelope().occurred(),p);
        check("COMMITTED".equals(r.getString("status"))&&r.getLong("revision")==revision&&
            d.factId().equals(r.getString("factId"))&&d.version()+1==r.getLong("version")&&
            CorrectionCodec.digest(expected).equals(r.getString("digest")),"Replacement receipt");
    }
    static String run(Context c,String meal,String injection){
        var m=CorrectionDetailClient.read(c,meal,0,1).detail();
        var i=CorrectionDetailClient.read(c,injection,0,1).detail();
        check(m!=null&&i!=null&&m.snapshotRevision()==14&&i.snapshotRevision()==14,"Seed snapshot");
        var old=((FactWire.MealData)m.envelope().payload()).meal();var row=old.items().get(0);
        var changed=new FactCodec.Meal(List.of(new FactCodec.MealLine(row.rowId(),row.productId(),row.source(),row.version(),
            row.unit(),row.portion(),new FactCodec.Nutrients(new BigDecimal("0.25"),null,row.nutrients().fatG(),null))),old.planId());
        var wrong=new FactWire.MealData(changed,old.totals());
        check("INVALID_INPUT".equals(CorrectionIpcProof.call(c,"replace-v1",command(m,"synthetic-replace-meal",wrong)).getString("status")),"Forged totals");
        var cmd=command(m,"synthetic-replace-meal",new FactWire.MealData(changed,changed.totals()));
        var result=CorrectionIpcProof.call(c,"replace-v1",cmd);
        verifyReceipt(result,m,"synthetic-replace-meal",new Meal(changed),15);
        verifyReceipt(CorrectionIpcProof.call(c,"replace-v1",cmd),m,"synthetic-replace-meal",new Meal(changed),15);
        var oldInjection=((FactWire.InjectionData)i.envelope().payload()).injection();
        var changedInjection=new FactCodec.Injection(oldInjection.medicationId(),oldInjection.insulinClass(),
            new BigDecimal("3"),oldInjection.mealFactId());
        var ir=CorrectionIpcProof.call(c,"replace-v1",command(i,"synthetic-replace-injection",new FactWire.InjectionData(changedInjection)));
        verifyReceipt(ir,i,"synthetic-replace-injection",new Injection(changedInjection),16);
        var m2=CorrectionDetailClient.read(c,meal,0,2).detail();
        var i2=CorrectionDetailClient.read(c,injection,0,2).detail();
        check(m2.snapshotRevision()==16&&i2.snapshotRevision()==16&&
            ((FactWire.MealData)m2.envelope().payload()).meal().totals().proteinG()==null&&
            ((FactWire.MealData)m2.envelope().payload()).meal().totals().carbsG().compareTo(new BigDecimal("0.25"))==0&&
            ((FactWire.InjectionData)i2.envelope().payload()).injection().mealFactId().equals(meal),"Retained detail and link");
        check("CONFLICT".equals(CorrectionIpcProof.call(c,"replace-v1",command(m,"synthetic-replace-stale",new FactWire.MealData(changed,changed.totals()))).getString("status")),"Stale replacement");
        check(TypedJournalClient.read(c,new Period(Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"))).revision()==16,"No duplicate revision");
        return "historical replacements; canonical receipt; replay; stale denied; nulls and links retained";
    }
}
