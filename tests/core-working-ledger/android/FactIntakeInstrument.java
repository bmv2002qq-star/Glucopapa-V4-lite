package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glukopapa.v4.lite.contract.FactCodec;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.*;

public final class FactIntakeInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
    @Override public void onStart() {
        var context=getTargetContext();
        var result=new Bundle();
        try {
            check(context.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"isolated test");
            context.deleteDatabase(CoreFactLedger.DB);
            try(var ledger=new CoreFactLedger(context)) {
                ledger.initializeProfile("owner");
                ledger.initializeProfile("other");
                var role2=ConfirmedFactWriter.Role.M02;
                var role3=ConfirmedFactWriter.Role.M03;
                var lease=new AtomicReference<>(new Lease(21000,"owner",0,role2,1));
                var shouldRevoke=new AtomicBoolean();
                var now=Instant.parse("2026-01-01T12:00:00Z");
                var port=new WorkingFactIntake((op,p,api)->{
                    if(shouldRevoke.getAndSet(false)) return lease.getAndSet(null);
                    return lease.get();
                },new ConfirmedFactWriter(ledger),()->now);
                var item=new FactCodec.MealLine("row","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                var meal=WorkingFactPayload.encode(new WorkingFactPayload.MealFact(new FactCodec.Meal(List.of(item),null)));
                check(port.submit(Operation.COMMIT_MEAL,"owner",1,"r",false,now,now,meal).code()==Code.DENIED,"no explicit confirmation");
                check(port.submit(Operation.COMMIT_MEAL,"other",1,"r",true,now,now,meal).code()==Code.DENIED,"wrong profile");
                check(port.submit(Operation.COMMIT_INJECTION,"owner",1,"r",true,now,now,meal).code()==Code.DENIED,"wrong role");
                check(port.submit(Operation.COMMIT_MEAL,"owner",1,"r",true,now.plusSeconds(1),now.plusSeconds(1),meal).code()==Code.INVALID,"future confirmation");
                shouldRevoke.set(true);
                check(port.submit(Operation.COMMIT_MEAL,"owner",1,"r",true,now,now,meal).code()==Code.RESTART &&
                    ledger.head("owner").revision()==0,"revoked grant makes no write");
                lease.set(new Lease(21000,"owner",0,role2,2));
                var first=port.submit(Operation.COMMIT_MEAL,"owner",1,"r",true,now,now,meal);
                check(first.code()==Code.OK && first.revision()==1 && first.id()!=null &&
                    first.equals(port.submit(Operation.COMMIT_MEAL,"owner",1,"r",true,now,now,meal)),"no duplicate");
                check(port.submit(Operation.COMMIT_MEAL,"owner",1,"r",true,now.minusSeconds(1),now,meal).code()==Code.CONFLICT,"altered replay");
                check(first.equals(port.receipt("owner",1,"r")),"owner receipt");
                lease.set(new Lease(22000,"owner",0,role3,2));
                check(port.receipt("owner",1,"r").code()==Code.NOT_FOUND,"no foreign receipt");
                var injection=WorkingFactPayload.encode(new WorkingFactPayload.InjectionFact(
                    new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,first.id())));
                var recorded=port.submit(Operation.COMMIT_INJECTION,"owner",1,"i",true,now,now,injection);
                check(recorded.code()==Code.OK && recorded.revision()==2,"linked recorded fact");
                ledger.getWritableDatabase().execSQL("UPDATE core_profile SET epoch=1 WHERE profile_id='owner'");
                check(port.submit(Operation.COMMIT_INJECTION,"owner",1,"stale",true,now,now,injection).code()==Code.RESTART &&
                    ledger.head("owner").revision()==2 && ledger.head("other").revision()==0,"stale epoch");
            }
            check(context.deleteDatabase(CoreFactLedger.DB),"cleanup");
            result.putString("result","PASS");
            result.putString("detail","explicit confirmation; role and profile; grant revocation; durable idempotent receipt; linked entry; stale epoch");
            finish(Activity.RESULT_OK,result);
        } catch(Exception|AssertionError e) {
            context.deleteDatabase(CoreFactLedger.DB);
            result.putString("result","FAIL");result.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
