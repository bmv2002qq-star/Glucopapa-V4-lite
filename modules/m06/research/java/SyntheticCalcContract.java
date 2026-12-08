package org.glukopapa.v4.lite.research.calc;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

/** Host fixture interface. Unit labels describe the input contract, not measurements or a dose. */
public final class SyntheticCalcContract {
    private SyntheticCalcContract(){}
    public enum Unit { CARBOHYDRATE_GRAMS, GLUCOSE_MMOL_L, GLUCOSE_MG_DL, SETTINGS_VERSION, INSULIN_UNITS, FIXTURE_UNITLESS }
    public enum Status { FIXTURE_INPUTS_MATCH, UNKNOWN, REFUSED, STALE }
    public enum Reason { NO_ENGINE, MISSING, DUPLICATE, UNIT, SNAPSHOT, SCOPE, EVIDENCE, EXPIRED, SHAPE }
    public record TaggedInput(Input input,Unit unit){}
    public record Outcome(Status status,Reason reason){}

    private static Unit required(Role role) {
        return switch(role){
            case MEAL,COB -> Unit.CARBOHYDRATE_GRAMS;
            case CGM -> Unit.GLUCOSE_MMOL_L;
            case SETTINGS -> Unit.SETTINGS_VERSION;
            case IOB -> Unit.INSULIN_UNITS;
        };
    }
    public static Outcome assess(Expected expected,List<TaggedInput> tagged) {
        if(expected==null||expected.snapshot()==null)return new Outcome(Status.REFUSED,Reason.SNAPSHOT);
        if(expected.snapshot().scope()!=Scope.FIXTURE)return new Outcome(Status.REFUSED,Reason.SCOPE);
        if(tagged==null||tagged.size()<Role.values().length)return new Outcome(Status.UNKNOWN,Reason.MISSING);
        if(tagged.size()>Role.values().length)return new Outcome(Status.REFUSED,Reason.DUPLICATE);
        var inputs=new ArrayList<Input>(Role.values().length);
        var found=EnumSet.noneOf(Role.class);
        for(var item:tagged){
            if(item==null||item.input()==null||item.input().role()==null)
                return new Outcome(Status.UNKNOWN,Reason.MISSING);
            var input=item.input();
            if(input.snapshot()!=null&&input.snapshot().scope()!=Scope.FIXTURE)
                return new Outcome(Status.REFUSED,Reason.SCOPE);
            if(!found.add(input.role()))return new Outcome(Status.REFUSED,Reason.DUPLICATE);
            if(item.unit()!=required(input.role()))return new Outcome(Status.REFUSED,Reason.UNIT);
            inputs.add(input);
        }
        return switch(SyntheticInputGate.check(expected,inputs)){
            case READY_FOR_FIXTURE -> new Outcome(Status.FIXTURE_INPUTS_MATCH,Reason.NO_ENGINE);
            case REFUSE_MISSING -> new Outcome(Status.UNKNOWN,Reason.MISSING);
            case REFUSE_DUPLICATE -> new Outcome(Status.REFUSED,Reason.DUPLICATE);
            case REFUSE_SNAPSHOT -> new Outcome(Status.REFUSED,Reason.SNAPSHOT);
            case REFUSE_SCOPE -> new Outcome(Status.REFUSED,Reason.SCOPE);
            case REFUSE_EVIDENCE -> new Outcome(Status.REFUSED,Reason.EVIDENCE);
            case REFUSE_STALE -> new Outcome(Status.STALE,Reason.EXPIRED);
            case REFUSE_SHAPE -> new Outcome(Status.REFUSED,Reason.SHAPE);
        };
    }
}
