package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Process;
import java.util.UUID;

public final class Q17ReviewRestartInstrument extends Instrumentation {
    private static final String PROFILE="q17-review-synthetic";
    private static final SessionReviewStore.Plan PLAN=new SessionReviewStore.Plan(PROFILE,0,1,"a".repeat(64));
    private Bundle args;
    @Override public void onCreate(Bundle args){super.onCreate(args);this.args=args;start();}
    private static void need(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    @Override public void onStart(){
        var ctx=getTargetContext();var out=new Bundle();
        try{
            need("org.glukopapa.v4.lite.core.ledgerprobe".equals(ctx.getPackageName())
                && android.os.Build.VERSION.SDK_INT==36 && "ranchu".equals(android.os.Build.HARDWARE),
                "Isolated Android 16 only");
            need(!ctx.getDatabasePath(CoreFactLedger.DB).exists(),"Journal must not exist");
            var store=new SessionReviewStore(ctx);
            String phase=args.getString("phase","");
            switch(phase){
                case "seed" -> {
                    need(store.reopen(PLAN)==null,"Fixture must be fresh");
                    var seeded=store.begin(PLAN);
                    need(seeded.equals(store.begin(PLAN)),"Repeated explicit entry should reuse review");
                    out.putString("session",seeded.session().toString());
                    out.putString("request",seeded.request().toString());
                }
                case "reopen_cancel" -> {
                    need(Process.myPid()!=Integer.parseInt(args.getString("previous_pid")),"Not a new process");
                    var old=store.reopen(PLAN);
                    need(old!=null && old.session().equals(UUID.fromString(args.getString("session")))
                        && old.request().equals(UUID.fromString(args.getString("request"))),"Identity changed");
                    var stale=new SessionReviewStore.Plan(PROFILE,0,2,"b".repeat(64));
                    need(store.reopen(stale)==null&&store.begin(stale)==null,"Stale plan was accepted or replaced review");
                    need(store.cancel(old),"Cancel not durable");
                }
                case "after_cancel" -> {
                    need(Process.myPid()!=Integer.parseInt(args.getString("previous_pid")),"Not a new process");
                    need(store.reopen(PLAN)==null,"Cancelled review revived after force-stop");
                    var fresh=store.begin(PLAN);
                    need(!fresh.session().equals(UUID.fromString(args.getString("session")))
                        && !fresh.request().equals(UUID.fromString(args.getString("request"))),"Cancelled identity reused");
                }
                default -> throw new IllegalArgumentException("Invalid phase");
            }
            need(!ctx.getDatabasePath(CoreFactLedger.DB).exists(),"Review touched journal");
            out.putString("pid",Integer.toString(Process.myPid()));
            out.putString("result","PASS");
            out.putString("evidence","Q17 REVIEW RESTART PASS "+phase);
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
