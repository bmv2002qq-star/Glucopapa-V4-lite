package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;

public final class Q27CorrectionFenceInstrument extends Instrumentation {
    private static final String PROFILE="q27-fence-fixture";
    private static final Instant T=Instant.parse("2026-02-01T12:00:00Z");
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void need(boolean ok,String detail){if(!ok)throw new AssertionError(detail);}
    private static FactCodec.Meal sample(){
        return new FactCodec.Meal(List.of(new FactCodec.MealLine("row","test-only","manual","v1",
            FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,null,null,null))),null);
    }
    @Override public void onStart(){
        var context=getTargetContext();var out=new Bundle();
        try{
            need("org.glukopapa.v4.lite.core.ledgerprobe".equals(context.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),
                "Isolated Android 16 only");
            need(!context.getDatabasePath(CoreFactLedger.DB).exists(),"Refuse existing ledger");
            String second;
            try(var ledger=new CoreFactLedger(context)){
                need(ledger.initializeProfile(PROFILE),"Initialize test profile");
                var writer=new ConfirmedFactWriter(ledger);
                var owner=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02);
                var first=writer.confirmMeal(owner,"q27-test-one",T,T,sample());
                var next=writer.confirmMeal(owner,"q27-test-two",T.plusSeconds(1),T.plusSeconds(1),sample());
                need(first.status()==CoreFactLedger.Status.COMMITTED&&next.status()==CoreFactLedger.Status.COMMITTED,"Seed two facts");
                second=next.factId();
            }
            CoreFactLedger.registerIsolatedV2((c,db)->{
                try(var sql=c.getAssets().open(WorkingCorrectionMigration.ASSET)){WorkingCorrectionMigration.apply(db,sql);}
            });
            try(var ledger=new CoreFactLedger(context)){
                var scope=new WorkingJournalReader.ReadScope(PROFILE,0);
                var query=new WorkingJournalReader.Query(T,T.plusSeconds(2),1);
                var reader=new WorkingJournalReader(ledger,new WorkingCorrectionJournalProjection(()->PROFILE));
                var factsHead=ledger.head(PROFILE);
                var preview=new WorkingCorrectionPreview(ledger,()->PROFILE,()->1000);
                var writer=new WorkingCorrectionWriter(ledger::getWritableDatabase,preview);
                var command=new CorrectionCodec.Request(new CorrectionCodec.Key(PROFILE,CorrectionCodec.Actor.M01,"q27-test-void",0),
                    second,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,1,CorrectionCodec.State.VOIDED,T.plusSeconds(1),null,null);
                class Source implements Q27ReadFence.Reader<WorkingJournalReader.Fact,WorkingJournalReader.Continuation> {
                    final boolean correct; boolean sawRefusal;
                    Source(boolean correct){this.correct=correct;}
                    public Q27ReadFence.Cut head(){
                        var h=reader.changeHead(scope);
                        return h==null?null:new Q27ReadFence.Cut(PROFILE,scope.epoch(),h.revision(),h.correctionSequence());
                    }
                    public Q27ReadFence.Page<WorkingJournalReader.Fact,WorkingJournalReader.Continuation>
                            page(WorkingJournalReader.Continuation cursor)throws IOException{
                        var p=reader.page(scope,query,cursor);
                        if(p.status()==WorkingJournalReader.Status.STALE_SNAPSHOT){
                            need(p.facts().isEmpty() && p.next()==null,"Stale reader yielded data");
                            sawRefusal=true;
                            return new Q27ReadFence.Page<>(head(),List.of(),null);
                        }
                        if(p.status()!=WorkingJournalReader.Status.OK)throw new IOException("Read unavailable");
                        if(correct && cursor==null){
                            need(p.next()!=null&&p.facts().size()==1,"First page not partial");
                            need(writer.confirmed(preview.prepare(command).ticket()).code()==WorkingCorrectionWriter.Code.SAVED,"Save test correction");
                            need(factsHead.equals(ledger.head(PROFILE)) && head().corrections()>p.correctionSequence(),"Expected correction-only change");
                        }
                        return new Q27ReadFence.Page<>(new Q27ReadFence.Cut(PROFILE,scope.epoch(),p.revision(),p.correctionSequence()),p.facts(),p.next());
                    }
                }
                var regular=new Source(false);
                var expected=regular.head();
                var pass=Q27ReadFence.read(expected,regular,WorkingJournalReader.Fact::id,4,8);
                need(pass.state()==Q27ReadFence.State.COMPLETE&&pass.rows().size()==2,"Stable reader did not complete");
                var changed=new Source(true);
                var stale=Q27ReadFence.read(expected,changed,WorkingJournalReader.Fact::id,4,8);
                need(changed.sawRefusal&&stale.state()==Q27ReadFence.State.STALE&&stale.rows().isEmpty(),"Correction permitted partial output");
                var fresh=Q27ReadFence.read(regular.head(),regular,WorkingJournalReader.Fact::id,4,8);
                need(fresh.state()==Q27ReadFence.State.COMPLETE&&fresh.rows().size()==1,"Fresh corrected read not complete");
            }
            out.putString("result","PASS");
            out.putString("evidence","Q27 ANDROID CORRECTION FENCE PASS: correction alone rejected old continuation, no partial rows");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
