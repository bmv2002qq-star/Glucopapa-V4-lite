package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.journal.JournalReport.Period;

public final class Q27WindowInstrument extends Instrumentation {
    private static final String PROFILE="q27-window-fixture";
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void need(boolean ok,String detail){if(!ok)throw new AssertionError(detail);}
    private static String meal(ConfirmedFactWriter writer,String nonce,Instant at){
        var line=new FactCodec.MealLine("row","synthetic-only","manual","v1",FactCodec.Unit.G,
                BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null));
        var receipt=writer.confirmMeal(new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02),
                nonce,at,at,new FactCodec.Meal(List.of(line),null));
        need(receipt.status()==CoreFactLedger.Status.COMMITTED,"Fixture fact unavailable");
        return receipt.factId();
    }
    private static List<String> read(WorkingJournalReader reader,WorkingJournalReader.ReadScope scope,Period p,long revision){
        var page=reader.page(scope,new WorkingJournalReader.Query(p.start(),p.end(),10),null);
        need(page.status()==WorkingJournalReader.Status.OK&&page.revision()==revision&&page.next()==null,
            "Expected complete query at identical revision");
        return page.facts().stream().map(WorkingJournalReader.Fact::id).toList();
    }
    @Override public void onStart(){
        var context=getTargetContext();var out=new Bundle();
        try{
            need("org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),
                "Isolated Android 16 only");
            need(!context.getDatabasePath(CoreFactLedger.DB).exists(),"Refusing existing ledger");
            try(var ledger=new CoreFactLedger(context)){
                need(ledger.initializeProfile(PROFILE),"Initialize sandbox profile");
                var zone=ZoneId.of("Europe/London");
                var spring=Period.days(LocalDate.of(2026,3,29),LocalDate.of(2026,3,30),zone);
                var fall=Period.days(LocalDate.of(2026,10,25),LocalDate.of(2026,10,26),zone);
                var sr=Period.last24Hours(spring.end());var fr=Period.last24Hours(fall.end());
                var writer=new ConfirmedFactWriter(ledger);
                meal(writer,"s-before",sr.start().minusNanos(1));
                var srOnly=meal(writer,"s-rolling",sr.start());
                var sBoth=meal(writer,"s-both",spring.start());
                meal(writer,"s-cutoff",spring.end());
                var fOnly=meal(writer,"f-calendar",fall.start());
                var fBoth=meal(writer,"f-both",fr.start());
                meal(writer,"f-cutoff",fall.end());
                var head=ledger.head(PROFILE);
                var scope=new WorkingJournalReader.ReadScope(PROFILE,head.epoch());
                var reader=new WorkingJournalReader(ledger);
                need(read(reader,scope,sr,head.revision()).equals(List.of(srOnly,sBoth)),"Spring rolling range");
                need(read(reader,scope,spring,head.revision()).equals(List.of(sBoth)),"Spring calendar range");
                need(read(reader,scope,fr,head.revision()).equals(List.of(fBoth)),"Fall rolling range");
                need(read(reader,scope,fall,head.revision()).equals(List.of(fOnly,fBoth)),"Fall calendar range");
                need(head.equals(ledger.head(PROFILE)),"Reading changed the journal");
            }
            out.putString("result","PASS");
            out.putString("evidence","Q27 ANDROID WINDOW PASS: exact rolling 24h versus both calendar clock changes; unchanged journal");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
