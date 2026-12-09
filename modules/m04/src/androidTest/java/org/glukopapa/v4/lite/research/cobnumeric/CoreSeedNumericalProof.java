package org.glukopapa.v4.lite.research.cobnumeric;

import android.content.Context;
import java.util.List;
import org.glukopapa.v4.lite.research.GoldenModelInput;
import static org.glukopapa.v4.lite.research.cobnumeric.FixtureCob.*;

public final class CoreSeedNumericalProof {
    private CoreSeedNumericalProof(){}
    private static void near(double a,double b){if(!Double.isFinite(a)||Math.abs(a-b)>1e-9)throw new IllegalStateException("COB reference mismatch");}
    public static String run(Context c,String phase)throws Exception{
        var in=GoldenModelInput.load(c,"COB",phase);
        var r=in.row();
        var s=new Snapshot(Scope.FIXTURE,GoldenModelInput.PROFILE,in.epoch(),in.revision(),in.settings(),in.digest(),GoldenModelInput.END,GoldenModelInput.DEADLINE);
        var meal=new Meal(r.id(),r.id()+"-event",r.version(),r.occurred(),Unit.FIXTURE_GRAMS,r.value().doubleValue(),
            new DurationRange(30,53,84,"qa-seed-v1"));
        var rows=List.of(meal);
        for(var model:CobCurves.Model.values()){
            var unknown=assess(new Evidence(s,false,rows,model),new Offered(s,rows),s.at());
            if(unknown.reason()!=Reason.INCOMPLETE||unknown.remaining()!=null)throw new IllegalStateException("Unproven history gave number");
            // Coverage authority is the independently known closed-world seed, never the provider's metadata.
            var result=assess(new Evidence(s,true,rows,model),new Offered(s,rows),s.at());
            if(result.reason()!=Reason.VERIFIED_SYNTHETIC||!s.equals(result.snapshot()))throw new IllegalStateException("COB failed");
            var band=result.remaining();
            if(model==CobCurves.Model.GAMMA){
                near(band.low(),0.12134050600762383);near(band.center(),0.12273936489846984);near(band.high(),0.12316327253710217);
            }else if(!(band.low()>0&&band.high()>=band.center()&&band.center()>=band.low()&&band.high()<r.value().doubleValue()))
                throw new IllegalStateException("Loop range lost");
        }
        return in.label();
    }
}
