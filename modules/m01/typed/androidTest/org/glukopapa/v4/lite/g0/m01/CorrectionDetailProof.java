package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.correction.CorrectionCodec.State;
import org.glukopapa.v4.lite.wire.FactWire;
final class CorrectionDetailProof{
    static void check(boolean ok,String label){if(!ok)throw new IllegalStateException(label);}
    static String run(Context c,String meal,String injection){
        var m=CorrectionDetailClient.read(c,meal,0,2).detail();
        var i=CorrectionDetailClient.read(c,injection,0,3).detail();
        check(m!=null&&m.state()==State.VOIDED&&m.snapshotRevision()==12,"Meal detail stamp");
        var rows=((FactWire.MealData)m.envelope().payload()).meal().items();
        check(rows.size()==2&&rows.get(0).productId().equals("synthetic-product-a")&&rows.get(1).nutrients().carbsG()==null,
            "Complete meal lines and unknown nutrient");
        check(i!=null&&i.state()==State.VOIDED&&i.snapshotRevision()==12,"Injection detail stamp");
        var recorded=((FactWire.InjectionData)i.envelope().payload()).injection();
        check(recorded.recordedUnits().compareTo(new BigDecimal("2"))==0&&recorded.mealFactId()==null,"Latest retained historical payload");
        check(CorrectionDetailClient.read(c,injection,0,1).status().equals("CONFLICT"),"Stale version denied");
        check(CorrectionDetailClient.read(c,meal,1,2).status().equals("UNKNOWN_OUTCOME"),"Wrong epoch denied");
        check(CorrectionDetailClient.read(c,"synthetic-absent",0,1).status().equals("NOT_AVAILABLE"),"Unknown id");
        check(CorrectionDetailClient.read(c,meal,0,2).detail().snapshotRevision()==12,"Read never writes");
        return "version-pinned detail; complete meal lines; latest historical payload; wrong epoch/version rejected; no write";
    }
}
