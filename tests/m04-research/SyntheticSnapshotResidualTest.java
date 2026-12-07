package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import static org.glukopapa.v4.lite.research.cob.SyntheticSnapshotResidual.*;

public final class SyntheticSnapshotResidualTest {
    private static final Instant T=Instant.parse("2026-07-01T00:00:00Z");
    private static final Cut CUT=new Cut("qa-plate","a".repeat(64),7,1,2,T,T.plusSeconds(12),10,14);
    private static final Row A=new Row("meal-a","same-name",2,13,new BigDecimal("8"),"qa-unitless");
    private static final Row B=new Row("meal-b","same-name",1,12,new BigDecimal("4"),"qa-unitless");
    private static final SyntheticResidual.Curve CURVE=new SyntheticResidual.Curve("qa-unitless",SyntheticResidual.Shape.RANGE,
        List.of(new SyntheticResidual.Band(250000,750000),new SyntheticResidual.Band(0,500000),new SyntheticResidual.Band(0,0)));
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static Outcome valuation(Cut cut,List<Row> offered,Instant now){
        return evaluate(new Expected(CUT,CURVE,List.of(A,B),true),new Submitted(cut,offered),now);
    }
    private static void unknown(Outcome o,Reason reason){
        check(o.status()==Status.UNKNOWN && o.reason()==reason && o.low()==null && o.high()==null,"EXPECTED UNKNOWN: "+o);
    }
    private static void band(Outcome o,String low,String high){
        check(o.status()==Status.RANGE && "qa-unitless".equals(o.curveVersion())
            && o.low().compareTo(new BigDecimal(low))==0 && o.high().compareTo(new BigDecimal(high))==0,"range: "+o);
    }
    public static void main(String[] args){
        band(valuation(CUT,List.of(B,A),T),"2","8");
        band(evaluate(new Expected(CUT,CURVE,List.of(),true),new Submitted(CUT,List.of()),T),"0","0");
        unknown(evaluate(new Expected(CUT,CURVE,List.of(),false),new Submitted(CUT,List.of()),T),Reason.INCOMPLETE);
        unknown(valuation(CUT,List.of(A,B),T.minusNanos(1)),Reason.STALE);
        unknown(valuation(CUT,List.of(A,B),CUT.validUntil()),Reason.STALE);
        var other=new Cut(CUT.fixture(),CUT.digest(),7,2,2,T,T.plusSeconds(12),10,14);
        unknown(valuation(other,List.of(A,B),T),Reason.MISMATCH);
        unknown(valuation(CUT,List.of(A),T),Reason.MISMATCH);
        unknown(valuation(CUT,List.of(A,A),T),Reason.INVALID);
        unknown(valuation(CUT,Collections.nCopies(501,A),T),Reason.INVALID);
        unknown(valuation(CUT,List.of(new Row(A.factId(),A.rowId(),1,A.tick(),A.amount(),A.parameterVersion()),B),T),Reason.MISMATCH);
        unknown(valuation(CUT,List.of(new Row(A.factId(),A.rowId(),2,A.tick(),new BigDecimal("9"),A.parameterVersion()),B),T),Reason.MISMATCH);
        unknown(valuation(CUT,List.of(new Row(A.factId(),A.rowId(),2,A.tick(),A.amount(),"wrong"),B),T),Reason.INVALID);
        var missing=new Row(A.factId(),A.rowId(),2,A.tick(),null,A.parameterVersion());
        unknown(evaluate(new Expected(CUT,CURVE,List.of(missing),true),new Submitted(CUT,List.of(missing)),T),Reason.UNKNOWN_AMOUNT);
        System.out.println("PASS 13 M04 host-only exact snapshot and row admission cases");
    }
}
