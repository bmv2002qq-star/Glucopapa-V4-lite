package org.glukopapa.v4.lite.research.iob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.ResultStamp.Status;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistory.*;
import static org.glukopapa.v4.lite.research.iob.SyntheticHistoryAdmission.*;
import static org.glukopapa.v4.lite.research.iob.SyntheticIobContract.*;

public final class SyntheticIobContractTest {
    private static final Instant AT=Instant.parse("2000-01-01T00:00:00Z"),END=AT.plusSeconds(10);
    private static final String DIGEST="a".repeat(64), MOD="fixture-model", PARAMS="fixture-params";
    private static final ModelPin PIN=new ModelPin(MOD,PARAMS);
    private static final Stamp S=new Stamp(Scope.SYNTHETIC,"qa-iob-proof",2,7,3,AT.minusSeconds(100),AT);
    private static final Cut CUT=new Cut(S,DIGEST,MOD,PARAMS,END);
    private static final Head RAPID=new Head("qa-rapid",2,6,AT.minusSeconds(10),AT.minusSeconds(5),
            Kind.RAPID,State.CONFIRMED,MOD,"fixture-q",BigDecimal.ONE);
    private static final Pinned PINNED=new Pinned(CUT,true,List.of(RAPID));
    private static final Offered FULL=new Offered(CUT,true,List.of(RAPID));

    private static void assertState(ModelPin pin,Pinned expected,Offered supplied,Instant now,Status status,Reason reason){
        var actual=assess(pin,expected,supplied,now);
        if(!actual.equals(new Availability(status,reason)) || actual.status()==Status.MODEL_ESTIMATE)
            throw new AssertionError("Expected "+status+" / "+reason+", got "+actual);
    }
    public static void main(String[] args){
        assertState(PIN,PINNED,FULL,AT,Status.UNKNOWN,Reason.NO_APPROVED_MODEL);
        assertState(PIN,new Pinned(CUT,true,List.of()),new Offered(CUT,true,List.of()),AT,Status.UNKNOWN,Reason.NO_APPROVED_MODEL);
        assertState(PIN,PINNED,new Offered(CUT,false,List.of(RAPID)),AT,Status.UNKNOWN,Reason.INCOMPLETE_HISTORY);
        var unknown=new Head(RAPID.id(),RAPID.version(),RAPID.recordedRevision(),RAPID.occurred(),RAPID.confirmed(),
                RAPID.kind(),RAPID.state(),RAPID.model(),RAPID.unit(),null);
        assertState(PIN,new Pinned(CUT,true,List.of(unknown)),new Offered(CUT,true,List.of(unknown)),AT,Status.UNKNOWN,Reason.UNKNOWN_INPUT);
        var work=new Stamp(Scope.WORK,S.profile(),S.epoch(),S.revision(),S.settingsRevision(),S.from(),S.asOf());
        assertState(PIN,PINNED,new Offered(new Cut(work,DIGEST,MOD,PARAMS,END),true,List.of(RAPID)),AT,Status.INVALID,Reason.INVALID_INPUT);
        assertState(PIN,new Pinned(new Cut(work,DIGEST,MOD,PARAMS,END),true,List.of(RAPID)),FULL,AT,Status.INVALID,Reason.INVALID_INPUT);
        assertState(PIN,PINNED,FULL,END,Status.STALE,Reason.STALE_HISTORY);
        assertState(PIN,PINNED,FULL,AT.minusNanos(1),Status.STALE,Reason.STALE_HISTORY);
        assertState(PIN,PINNED,new Offered(new Cut(S,"b".repeat(64),MOD,PARAMS,END),true,List.of(RAPID)),AT,Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        assertState(new ModelPin(MOD,"other"),PINNED,FULL,AT,Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        assertState(PIN,PINNED,new Offered(CUT,true,List.of(RAPID,RAPID)),AT,Status.INVALID,Reason.INVALID_INPUT);
        assertState(null,PINNED,FULL,AT,Status.INVALID,Reason.INVALID_INPUT);
        if(Availability.class.getRecordComponents().length!=2)
            throw new AssertionError("No numeric or record payload allowed in availability");
        System.out.println("PASS 13 M05 history, model identity and status contract assertions");
    }
}
