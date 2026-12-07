package org.glukopapa.v4.lite.research.iob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.*;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;

public final class SyntheticHistoryAdmissionTest {
    private static final Instant T=Instant.parse("2026-07-01T00:00:00Z");
    private static final Stamp S=new Stamp(Scope.SYNTHETIC,"qa-history",2,8,3,T.minusSeconds(10),T);
    private static final Cut C=new Cut(S,"b".repeat(64),"fixture-model","p1",T.plusSeconds(7));
    private static Head head(String id,long version,Kind kind,State state){
        return new Head(id,version,8,T.minusSeconds(3),T.minusSeconds(2),kind,state,"fixture-model","fixture-q",new BigDecimal("3"));
    }
    private static final Head ACTIVE=head("a",2,Kind.RAPID,State.CONFIRMED);
    private static final Head VOID=head("v",2,Kind.RAPID,State.VOIDED);
    private static final Head BASAL=head("b",1,Kind.BASAL,State.CONFIRMED);
    private static final Pinned PIN=new Pinned(C,true,List.of(ACTIVE,VOID,BASAL));
    private static void eq(Admitted actual,Decision decision,Head... rows){
        if(actual.decision()!=decision || !actual.heads().equals(List.of(rows)))throw new AssertionError(actual);
    }
    public static void main(String[] args){
        eq(admit(PIN,new Offered(C,true,List.of(BASAL,ACTIVE,VOID)),T),Decision.INPUTS_ONLY,ACTIVE);
        eq(admit(PIN,new Offered(C,true,List.of(ACTIVE,BASAL)),T),Decision.MISMATCH);
        eq(admit(PIN,new Offered(C,true,List.of(head("a",1,Kind.RAPID,State.CONFIRMED),VOID,BASAL)),T),Decision.MISMATCH);
        eq(admit(PIN,new Offered(C,true,List.of(ACTIVE,VOID,ACTIVE)),T),Decision.INVALID);
        eq(admit(PIN,new Offered(C,false,PIN.heads()),T),Decision.INCOMPLETE);
        eq(admit(PIN,new Offered(C,true,PIN.heads()),C.validUntil()),Decision.STALE);
        eq(admit(PIN,new Offered(new Cut(S,C.snapshotDigest(),C.model(),"p2",C.validUntil()),true,PIN.heads()),T),Decision.MISMATCH);
        eq(admit(new Pinned(C,true,List.of()),new Offered(C,true,List.of()),T),Decision.INPUTS_ONLY);
        System.out.println("PASS 8 M05 host-only exact input admission cases, no IOB result");
    }
}
