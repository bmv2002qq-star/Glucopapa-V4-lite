package org.glukopapa.v4.lite.working;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import java.util.Set;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.security.AccessPolicy.*;

public final class ProbeJournalProvider extends WorkingJournalContentPort {
    private WorkingJournalPort port;
    @Override WorkingJournalPort journal() { return port; }
    @Override public boolean onCreate() {
        var context = getContext();
        var expected=ProbePin.HOME?"org.glukopapa.v4.lite.core":"org.glukopapa.v4.lite.core.portprobe";
        if (context == null || !context.getPackageName().equals(expected)) return false;
        if(ProbePin.MIDNIGHT)CoreFactLedger.registerFreshFunctionalV2((c,db)->{
            try(var sql=c.getAssets().open(WorkingCorrectionMigration.ASSET)){WorkingCorrectionMigration.apply(db,sql);}
        });
        var ledger = new CoreFactLedger(context);
        ledger.initializeProfile("probe");
        var writer = new ConfirmedFactWriter(ledger);
        var owner = new ConfirmedFactWriter.VerifiedScope("probe",0,ConfirmedFactWriter.Role.M02);
        var t = Instant.parse("2026-01-01T00:00:00Z");
        var meal = new FactCodec.Meal(List.of(new FactCodec.MealLine("row","fixture","source","v1",
            FactCodec.Unit.G,BigDecimal.ONE,new FactCodec.Nutrients(null,BigDecimal.ZERO,null,null))),null);
        if(ProbePin.MIDNIGHT)seedMidnight(ledger,writer,owner,t,meal);
        else writer.confirmMeal(owner,"first",t,t,meal);
        if(!ProbePin.MIDNIGHT)writer.confirmMeal(owner,"second",t.plusSeconds(1),t.plusSeconds(1),meal);
        if(ProbePin.LARGE || (ProbePin.SPARSE && !ProbePin.MIDNIGHT)){
            var db=ledger.getWritableDatabase();
            db.beginTransaction();
            try{
                for(int i=2;i<(ProbePin.SPARSE?101:531);i++)writer.confirmMeal(owner,"row-"+i,t.plusSeconds(i),t.plusSeconds(i),meal);
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }
        if(ProbePin.RANGE){
            var shots=new ConfirmedFactWriter.VerifiedScope("probe",0,ConfirmedFactWriter.Role.M03);
            var injection=new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,null);
            for(int i:new int[]{-31,-29,-7,-6,1}){
                var time=t.plusSeconds(i*86400L);
                writer.confirmInjection(shots,"shot"+i,time,time,injection);
            }
        }
        String pkg = "org.glukopapa.v4.lite.m01";
        var entry = new Registry(org.glukopapa.v4.lite.security.AccessPolicy.Module.M01,pkg,ProbePin.SHA,Domain.WORK,1,1,true,"probe",Set.of(Port.READ_PAGE));
        var reader=ProbePin.MIDNIGHT?new WorkingJournalReader(ledger,new WorkingCorrectionJournalProjection(()->"probe"))
            :ProbePin.SPARSE
            ?new WorkingJournalReader(ledger,(db,scope,revision)->new WorkingJournalReader.ProjectedSnapshot(){
                @Override public long correctionSequence(){return 1;}
                @Override public WorkingJournalReader.Effective apply(WorkingJournalReader.Fact row){
                    boolean hidden=row.occurred().isBefore(t.plusSeconds(100));
                    return hidden?new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VOIDED,null)
                        :new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VISIBLE,row.payload());
                }
            }):new WorkingJournalReader(ledger);
        port = WorkingJournalPort.forBinder(context,p -> pkg.equals(p) ? entry : null,
            () -> new WorkingJournalReader.ReadScope("probe",0),reader);
        return true;
    }
    private static void seedMidnight(CoreFactLedger ledger,ConfirmedFactWriter writer,
            ConfirmedFactWriter.VerifiedScope owner,Instant when,FactCodec.Meal meal){
        var ids=new TreeSet<String>();
        for(int i=0;i<101;i++){
            var receipt=writer.confirmMeal(owner,"midnight-"+i,when,when,meal);
            if(receipt.status()!=CoreFactLedger.Status.COMMITTED || !ids.add(receipt.factId()))
                throw new IllegalStateException("Expected distinct confirmed meals");
        }
        var preview=new WorkingCorrectionPreview(ledger,()->"probe",android.os.SystemClock::elapsedRealtime);
        var corrections=new WorkingCorrectionWriter(ledger::getWritableDatabase,preview);
        for(String id:ids.headSet(ids.last())){
            var key=new CorrectionCodec.Key("probe",CorrectionCodec.Actor.M01,"void-"+id,0);
            var voidMeal=new CorrectionCodec.Request(key,id,CorrectionCodec.Actor.M02,FactIntent.Kind.MEAL,
                1,CorrectionCodec.State.VOIDED,when,null,null);
            if(corrections.confirmed(preview.prepare(voidMeal).ticket()).code()!=WorkingCorrectionWriter.Code.SAVED)
                throw new IllegalStateException("Expected confirmed meal void");
        }
    }
}
