package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class Q17ReceiptFenceInstrument extends Instrumentation {
    private static final String PROFILE="q17-receipt-synthetic";
    private static final Instant AT=Instant.parse("2026-06-01T00:00:00Z");
    private static final UUID REQUEST_A=new UUID(0,1),REQUEST_B=new UUID(0,2),SESSION=new UUID(0,3);
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void need(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static SessionReceiptFence.Receipt committed(CoreFactLedger.Receipt r){
        if(r.status()!=CoreFactLedger.Status.COMMITTED)return null;
        return new SessionReceiptFence.Receipt(UUID.fromString(r.factId()),r.revision(),r.digest());
    }
    private static ConfirmedFactWriter.VerifiedScope scope(){
        return new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02);
    }
    private static FactCodec.Meal meal(){
        return new FactCodec.Meal(List.of(new FactCodec.MealLine("row","synthetic-only","manual","v1",
            FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null))),null);
    }
    private static Set<String> facts(CoreFactLedger ledger,CoreFactLedger.Head head){
        var page=new WorkingJournalReader(ledger).page(new WorkingJournalReader.ReadScope(PROFILE,head.epoch()),
            new WorkingJournalReader.Query(AT.minusSeconds(1),AT.plusSeconds(1),10),null);
        need(page.status()==WorkingJournalReader.Status.OK&&page.next()==null&&page.revision()==head.revision()
            &&page.facts().size()==2,"Expected exactly both fixture facts");
        return page.facts().stream().map(WorkingJournalReader.Fact::id).collect(Collectors.toSet());
    }
    @Override public void onStart(){
        var ctx=getTargetContext();var out=new Bundle();
        try{
            need("org.glukopapa.v4.lite.core.ledgerprobe".equals(ctx.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),
                "Isolated Android 16 only");
            need(!ctx.getDatabasePath(CoreFactLedger.DB).exists(),"Refusing existing ledger");
            SessionReceiptFence.Receipt a,b;CoreFactLedger.Head head;
            try(var ledger=new CoreFactLedger(ctx)){
                need(ledger.initializeProfile(PROFILE),"Initialize fixture");
                var writer=new ConfirmedFactWriter(ledger);
                a=committed(writer.confirmMeal(scope(),REQUEST_A.toString(),AT,AT,meal()));
                b=committed(writer.confirmMeal(scope(),REQUEST_B.toString(),AT,AT,meal()));
                need(a!=null&&b!=null&&!a.factId().equals(b.factId()),"Two distinct genuine receipts");
                head=ledger.head(PROFILE);
                need(head.epoch()==0&&head.revision()==2,"Fixture revision");
            }
            var pinned=new SessionReceiptFence.Operation(SESSION,PROFILE,0,SessionReceiptFence.Role.MEAL,REQUEST_A);
            try(var ledger=new CoreFactLedger(ctx)){
                var writer=new ConfirmedFactWriter(ledger);
                var expected=Set.of(a.factId().toString(),b.factId().toString());
                need(facts(ledger,head).equals(expected),"Fixture IDs before lookup");
                SessionReceiptFence.CommittedReader reader=(profile,epoch,role,id)->{
                    need(role==SessionReceiptFence.Role.MEAL,"Unexpected role");
                    return committed(writer.receipt(new ConfirmedFactWriter.VerifiedScope(profile,epoch,
                        ConfirmedFactWriter.Role.M02),id.toString()));
                };
                need(SessionReceiptFence.attribute(pinned,SESSION,PROFILE,0,b,reader)==null,
                    "Genuine receipt for same instant, different request must be refused");
                for(int i=0;i<2;i++)need(a.equals(SessionReceiptFence.attribute(pinned,SESSION,PROFILE,0,a,reader)),
                    "Reopened CORE must resolve the same receipt");
                var absent=new SessionReceiptFence.Operation(SESSION,PROFILE,0,SessionReceiptFence.Role.MEAL,new UUID(0,4));
                need(SessionReceiptFence.attribute(absent,SESSION,PROFILE,0,a,reader)==null,"Absent request must not resolve");
                need(head.equals(ledger.head(PROFILE))&&facts(ledger,head).equals(expected),"Lookup altered journal");
            }
            out.putString("result","PASS");
            out.putString("evidence","Q17 ANDROID REAL RECEIPT PASS: same-time genuine decoy refused, exact receipt after DB reopen, unchanged journal");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
