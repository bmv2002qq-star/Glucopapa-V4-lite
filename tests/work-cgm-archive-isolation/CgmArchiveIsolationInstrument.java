package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.glukopapa.v4.lite.cgm.ArchiveReviewFixture;
import org.glukopapa.v4.lite.cgm.XdripSgvAdapter;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Same test profile, archived sample accepted only in its separate untrusted store. */
public final class CgmArchiveIsolationInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}

    @Override public void onStart(){
        var out=new Bundle();
        var context=getTargetContext();
        if(!"org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
                || Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE)){
            out.putString("result","REFUSED: requires isolated Android 16 emulator");
            finish(Activity.RESULT_CANCELED,out);return;
        }
        String profile=WorkingOwnerState.PROFILE;
        Instant now=Instant.parse("2026-01-01T12:00:00Z");
        Instant start=now.minusSeconds(180);
        Instant anchor=now.minusSeconds(20);
        var expected=archiveCase(profile,anchor,now);
        try(var ledger=new CoreFactLedger(context);var store=new WorkingCgmStore(context)){
            require(ledger.initializeProfile(profile),"Fixture owner was not initialized");
            var writer=new ConfirmedFactWriter(ledger);
            Instant at=start.plusSeconds(5);
            var line=new FactCodec.MealLine("row","synthetic-only","owner","v1",FactCodec.Unit.G,
                    BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null));
            var receipt=writer.confirmMeal(new ConfirmedFactWriter.VerifiedScope(profile,0,ConfirmedFactWriter.Role.M02),
                    "archive-separation-meal",at,at,new FactCodec.Meal(List.of(line),null));
            var head=ledger.head(profile);
            var reader=new WorkingJournalReader(ledger);
            var scope=new WorkingJournalReader.ReadScope(profile,head.epoch());
            var query=new WorkingJournalReader.Query(start,now,10);
            var before=reader.page(scope,query,null);
            require(before.status()==WorkingJournalReader.Status.OK && before.facts().size()==1
                    && before.facts().get(0).id().equals(receipt.factId()),"Expected one factual meal before archive save");
            try(var archive=new WorkWebHistoryArchive(context)){
                var saved=archive.save(head.epoch(),expected);
                require(!saved.conflict()&&saved.added()==1,"Synthetic unverified row was not archived");
            }
            try(var archive=new WorkWebHistoryArchive(context)){
                var retained=archive.recent(head.epoch(),now.toEpochMilli(),context);
                require(!retained.clipped()&&retained.points().size()==1,"Archive did not retain the raw row after reopen");
            }
            var view=WorkingJournalTimeline.read(reader,scope,query,store,Optional.empty(),
                    now,Duration.ofMinutes(5),Duration.ofMinutes(5),10);
            require(view.status()==WorkingJournalTimeline.Status.OK
                    && view.cgmStatus().equals(Optional.of(WorkingCgmProjection.Status.SOURCE_NOT_APPROVED))
                    && view.cgmProjection().orElseThrow().graph().isEmpty(),"Archive improperly reached trusted CGM projection");
            require(view.rows().size()==1&&view.rows().get(0).id().equals(receipt.factId()),
                    "Archive entered journal timeline or displaced factual meal");
            var after=reader.page(scope,query,null);
            require(head.equals(ledger.head(profile))&&before.facts().equals(after.facts()),"Journal changed");
            out.putString("result","PASS");
            out.putString("evidence","One raw archive row retained; no approved CGM graph; exact journal fact and revision unchanged");
        }catch(RuntimeException|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
        }
        finish("PASS".equals(out.getString("result"))?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
    private static XdripSgvAdapter.HistoryReview archiveCase(String profile,Instant anchor,Instant now){
        var history=ArchiveReviewFixture.review(profile,anchor,now);
        require(history.state()==XdripSgvAdapter.HistoryState.MATCHED_UNVERIFIED
                && !history.historyProven()&&history.readings().size()==1,"Invalid synthetic anchor fixture");
        return history;
    }
}
