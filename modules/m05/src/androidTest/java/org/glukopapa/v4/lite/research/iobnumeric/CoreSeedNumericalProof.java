package org.glukopapa.v4.lite.research.iobnumeric;

import android.content.Context;
import java.util.List;
import org.glukopapa.v4.lite.research.GoldenModelInput;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.*;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;
import static org.glukopapa.v4.lite.research.iobnumeric.FixtureIob.*;

public final class CoreSeedNumericalProof {
    private CoreSeedNumericalProof(){}
    public static String run(Context c,String phase)throws Exception{
        var in=GoldenModelInput.load(c,"IOB",phase);
        var r=in.row();
        var stamp=new Stamp(Scope.SYNTHETIC,GoldenModelInput.PROFILE,in.epoch(),in.revision(),in.settings(),GoldenModelInput.START,GoldenModelInput.END);
        var p=new Parameters("qa-seed-v1",360,75);
        var cut=new Cut(stamp,in.digest(),MODEL,p.version(),GoldenModelInput.DEADLINE);
        var row=new Head(r.id(),r.version(),r.factRevision(),r.occurred(),r.confirmed(),Kind.RAPID,State.CONFIRMED,MODEL,UNIT,r.value());
        var rows=List.of(row);
        var unknown=estimate(new Pin(new Pinned(cut,false,rows),p),new Offered(cut,false,rows),stamp.asOf());
        if(unknown.reason()!=Reason.INCOMPLETE||unknown.remaining()!=null)throw new IllegalStateException("Unproven history gave number");
        var result=estimate(new Pin(new Pinned(cut,true,rows),p),new Offered(cut,true,rows),stamp.asOf());
        if(result.status()!=FixtureIob.Status.ESTIMATE||!cut.equals(result.cut())||
            !Double.isFinite(result.remaining())||Math.abs(result.remaining()-0.9998445692118758)>1e-9)
            throw new IllegalStateException("IOB reference mismatch");
        return in.label();
    }
}
