package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** A historical draft identity, never a portion, permission, or recovery reference. */
record PlanFactContext(long epoch,long revision,String digest) {
    static final String ACTION="org.glukopapa.v4.lite.OPEN_FACT_WITH_PLAN_CONTEXT";
    private static final long LIMIT=9_007_199_254_740_991L;
    private static final Pattern LINK=Pattern.compile("local-plan-v1:([0-9]{1,16}):([0-9]{1,16}):([a-f0-9]{64})");
    PlanFactContext{
        if(epoch<0||epoch>LIMIT||revision<1||revision>LIMIT||digest==null||!digest.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException("Invalid local plan context");
    }
    static PlanFactContext from(Intent intent){
        if(intent==null||intent.getAction()==null)return null;
        if(!ACTION.equals(intent.getAction())||intent.getData()!=null||intent.getClipData()!=null)
            throw new IllegalArgumentException("Invalid local fact route");
        return new PlanFactContext(intent.getLongExtra("context-epoch",-1),intent.getLongExtra("context-revision",-1),
            intent.getStringExtra("context-digest"));
    }
    Intent launch(Activity from){
        return new Intent(from,CoreLocalMealActivity.class).setAction(ACTION).putExtra("context-epoch",epoch)
            .putExtra("context-revision",revision).putExtra("context-digest",digest);
    }
    boolean matches(Activity screen){
        if(CoreMealWorkflowActivity.activeEpoch(screen)!=epoch)return false;
        try(var plan=new PrivateMealPlan(screen,WorkingOwnerState.PROFILE)){
            var exact=plan.load();
            return exact.revision()==revision && !exact.rows().isEmpty()
                && MessageDigest.isEqual(HexFormat.of().parseHex(digest),CoreMealWorkflowActivity.stamp(exact))
                && CoreMealWorkflowActivity.activeEpoch(screen)==epoch;
        }catch(IOException|RuntimeException denied){return false;}
    }
    String factualLink(){return "local-plan-v1:"+epoch+":"+revision+":"+digest;}
    static long linkedRevision(String link){
        if(link==null)return -1;
        var m=LINK.matcher(link);
        if(!m.matches())return -1;
        try{return new PlanFactContext(Long.parseLong(m.group(1)),Long.parseLong(m.group(2)),m.group(3)).revision();}
        catch(RuntimeException unsupported){return -1;}
    }
}
