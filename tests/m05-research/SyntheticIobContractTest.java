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
    private static void reportState(Report report,ModelPin model,Pinned current,Instant now,Status status,Reason reason){
        var actual=read(report,model,current,now);
        if(!actual.equals(new Availability(status,reason)))
            throw new AssertionError("Report status: expected "+status+" / "+reason+", got "+actual);
    }
    private static void reportVersions(){
        var report=capture(PIN,PINNED,FULL,AT.plusSeconds(1));
        if(report==null || !"m05-availability-v1".equals(report.version()))
            throw new AssertionError("Missing versioned report");
        reportState(report,PIN,PINNED,AT.plusSeconds(2),Status.UNKNOWN,Reason.NO_APPROVED_MODEL);
        reportState(report,PIN,PINNED,AT,Status.STALE,Reason.STALE_HISTORY);
        reportState(report,PIN,PINNED,END,Status.STALE,Reason.STALE_HISTORY);
        reportState(report,new ModelPin(MOD,"next"),PINNED,AT.plusSeconds(2),Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        for(var s:List.of(
            new Stamp(Scope.SYNTHETIC,S.profile(),S.epoch()+1,S.revision(),S.settingsRevision(),S.from(),S.asOf()),
            new Stamp(Scope.SYNTHETIC,S.profile(),S.epoch(),S.revision()+1,S.settingsRevision(),S.from(),S.asOf()),
            new Stamp(Scope.SYNTHETIC,S.profile(),S.epoch(),S.revision(),S.settingsRevision()+1,S.from(),S.asOf()))){
            reportState(report,PIN,new Pinned(new Cut(s,DIGEST,MOD,PARAMS,END),true,List.of(RAPID)),
                AT.plusSeconds(2),Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        }
        var corrected=new Head(RAPID.id(),RAPID.version()+1,7,RAPID.occurred(),RAPID.confirmed(),Kind.RAPID,
                State.VOIDED,null,null,null);
        reportState(report,PIN,new Pinned(CUT,true,List.of(corrected)),AT.plusSeconds(2),Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        reportState(report,PIN,new Pinned(CUT,false,List.of(RAPID)),AT.plusSeconds(2),Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        reportState(report,PIN,new Pinned(new Cut(S,"b".repeat(64),MOD,PARAMS,END),true,List.of(RAPID)),
            AT.plusSeconds(2),Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        if(capture(PIN,PINNED,FULL,END)!=null || capture(PIN,PINNED,new Offered(CUT,true,List.of()),AT)!=null)
            throw new AssertionError("Invalid or expired input issued a report");
        var partial=capture(PIN,PINNED,new Offered(CUT,false,List.of(RAPID)),AT);
        reportState(partial,PIN,PINNED,AT,Status.UNKNOWN,Reason.INCOMPLETE_HISTORY);
        reportState(partial,PIN,new Pinned(CUT,true,List.of()),AT,Status.INVALID,Reason.SNAPSHOT_MISMATCH);
        System.out.println("PASS M05 versioned nonnumeric report refuses changed and expired snapshots");
    }

    public static void main(String[] args){
        reportVersions();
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
        var basal=new Head("qa-basal",1,5,RAPID.occurred(),RAPID.confirmed(),Kind.BASAL,State.CONFIRMED,null,null,null);
        var voidedBasal=new Head("qa-basal",2,7,RAPID.occurred(),RAPID.confirmed(),Kind.BASAL,State.VOIDED,null,null,null);
        for(var history:List.of(List.of(basal),List.of(basal,RAPID),List.of(voidedBasal,RAPID),List.<Head>of())){
            var expectedHistory=new Pinned(CUT,true,history);var offeredHistory=new Offered(CUT,true,history);
            var result=admit(expectedHistory,offeredHistory,AT);
            if(!result.heads().equals(history.contains(RAPID)?List.of(RAPID):List.of())
                || result.decision()!=Decision.INPUTS_ONLY
                || result.basal()!=(history.contains(basal)?BasalDisposition.EXCLUDED_FROM_RAPID:BasalDisposition.NO_CONFIRMED_BASAL))
                throw new AssertionError("Wrong separation of basal and rapid fixture records");
            assertState(PIN,expectedHistory,offeredHistory,AT,Status.UNKNOWN,Reason.NO_APPROVED_MODEL);
        }
        var partial=admit(new Pinned(CUT,true,List.of(basal)),new Offered(CUT,false,List.of(basal)),AT);
        if(partial.basal()!=BasalDisposition.NOT_EVALUATED || !partial.heads().isEmpty())
            throw new AssertionError("Incomplete history exposed classification");
        if(Availability.class.getRecordComponents().length!=2)
            throw new AssertionError("No numeric or record payload allowed in availability");
        System.out.println("PASS M05 status, separation of rapid and basal history, and no numeric result");
    }
}
