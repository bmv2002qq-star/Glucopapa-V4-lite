package org.glukopapa.v4.lite.research.calc;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import static org.glukopapa.v4.lite.research.calc.SyntheticInputGate.*;

final class SyntheticCgmInputTest {
    private static final Instant CUT=Instant.parse("2000-01-01T00:00:00Z"),END=CUT.plusSeconds(10);
    private static final Snapshot SNAP=new Snapshot(Scope.FIXTURE,"fixture",1,2,3,"a".repeat(64),CUT);
    private static final CgmIntake.Source SOURCE=new CgmIntake.Source("fixture","invented",true);
    private static final Duration MAX=Duration.ofMinutes(1);
    private static CgmIntake.Raw raw(CgmIntake.Unit unit,long age,String value){
        return new CgmIntake.Raw("row",value==null?null:new BigDecimal(value),unit,CUT.minusSeconds(age),null);
    }
    private static SyntheticCgmInput.Pin pin(CgmIntake.Source source,CgmIntake.Raw raw){
        return new SyntheticCgmInput.Pin(SNAP,source,raw,CUT,MAX,END,"quality-pin");
    }
    private static SyntheticCalcContract.TaggedInput prepared(CgmIntake.Unit unit,long age,String value,
                                                               CgmIntake.Source source){
        var r=raw(unit,age,value);
        return SyntheticCgmInput.prepare(pin(source,r),new SyntheticCgmInput.Offered(SNAP,source,r,CUT)).orElseThrow();
    }
    private static void require(boolean yes){ if(!yes)throw new AssertionError(); }
    public static void main(String[] args){
        var mmol=CgmIntake.Unit.MMOL_L;
        var r=raw(mmol,1,"7");
        require(prepared(mmol,1,"7",SOURCE).input().state()==State.READY);
        var boundary=prepared(mmol,60,"7",SOURCE).input();
        require(boundary.state()==State.READY&&boundary.expires().equals(CUT.plusNanos(1)));
        require(prepared(mmol,61,"7",SOURCE).input().state()==State.UNKNOWN);
        require(prepared(mmol,-1,"7",SOURCE).input().state()==State.UNKNOWN);
        require(prepared(mmol,1,null,SOURCE).input().state()==State.UNKNOWN);
        require(prepared(mmol,1,"0",SOURCE).input().state()==State.UNKNOWN);
        require(prepared(mmol,1,"7",new CgmIntake.Source("fixture","invented",false)).input().state()==State.UNKNOWN);
        var noUnit=raw(CgmIntake.Unit.UNKNOWN,1,"7");
        require(SyntheticCgmInput.prepare(pin(SOURCE,noUnit),new SyntheticCgmInput.Offered(SNAP,SOURCE,noUnit,CUT)).isEmpty());
        var wrong=prepared(CgmIntake.Unit.MG_DL,1,"126",SOURCE);
        require(wrong.unit()==SyntheticCalcContract.Unit.GLUCOSE_MG_DL&&wrong.input().state()==State.UNKNOWN);
        require(SyntheticCgmInput.prepare(pin(SOURCE,r),
            new SyntheticCgmInput.Offered(SNAP,SOURCE,raw(mmol,1,"8"),CUT)).isEmpty());
        require(SyntheticCgmInput.prepare(pin(SOURCE,r),
            new SyntheticCgmInput.Offered(SNAP,new CgmIntake.Source("fixture","other",true),r,CUT)).isEmpty());
        var work=new Snapshot(Scope.WORK,"fixture",1,2,3,SNAP.inputDigest(),CUT);
        require(SyntheticCgmInput.prepare(new SyntheticCgmInput.Pin(work,SOURCE,r,CUT,MAX,END,"quality-pin"),
            new SyntheticCgmInput.Offered(work,SOURCE,r,CUT)).isEmpty());
        var offer=new SyntheticCgmInput.Offered(SNAP,SOURCE,r,CUT);
        var longAge=new SyntheticCgmInput.Pin(SNAP,SOURCE,r,CUT,Duration.ofSeconds(Long.MAX_VALUE),END,"quality-pin");
        var bounded=SyntheticCgmInput.prepare(longAge,offer).orElseThrow().input();
        require(bounded.state()==State.READY&&bounded.expires().equals(END));
        var exactDeadline=new SyntheticCgmInput.Pin(SNAP,SOURCE,r,CUT,Duration.ofSeconds(11).minusNanos(1),END,"quality-pin");
        var coincident=SyntheticCgmInput.prepare(exactDeadline,offer).orElseThrow().input();
        require(coincident.state()==State.READY&&coincident.expires().equals(END));
        System.out.println("PASS 14 isolated CGM cases: freshness, exact source pin, no conversion and no WORK admission");
    }
}
