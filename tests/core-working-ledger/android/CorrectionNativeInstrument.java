package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class CorrectionNativeInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private WorkingV2DetailActivity open(){
        return (WorkingV2DetailActivity)startActivitySync(new Intent(getTargetContext(),WorkingV2DetailActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private AccessibilityNodeInfo find(String text){
        long limit=SystemClock.elapsedRealtime()+15_000;
        while(SystemClock.elapsedRealtime()<limit){
            var root=getUiAutomation().getRootInActiveWindow();
            if(root!=null)for(var node:root.findAccessibilityNodeInfosByText(text))
                if(node.getPackageName()!=null && WorkingV2DetailActivity.TRIAL.contentEquals(node.getPackageName()))return node;
            SystemClock.sleep(180);
        }
        throw new AssertionError("UI not found: "+text);
    }
    private void click(String title){
        check(find(title).performAction(AccessibilityNodeInfo.ACTION_CLICK),"Native tap unavailable: "+title);
    }
    private void enter(WorkingV2DetailActivity a,String s){
        runOnMainSync(()->{a.amount.setText(s);check(a.review.performClick(),"Review button");});
    }
    @Override public void onStart(){
        var context=getTargetContext();var out=new Bundle();
        WorkingV2DetailActivity a=null;
        try{
            check(WorkingV2DetailActivity.TRIAL.equals(context.getPackageName()),"Isolated probe only");
            try(var original=new CoreFactLedger(context)){
                check(original.initializeProfile(WorkingV2DetailActivity.PROFILE),"Fresh synthetic profile");
                var t=Instant.now().minusSeconds(30).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
                var line=new FactCodec.MealLine("r","fixture","manual","1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                var scope=new ConfirmedFactWriter.VerifiedScope(WorkingV2DetailActivity.PROFILE,0,ConfirmedFactWriter.Role.M02);
                check(new ConfirmedFactWriter(original).confirmMeal(scope,"init",t,t,new FactCodec.Meal(List.of(line),null)).revision()==1,
                    "Synthetic base");
            }
            a=open();find("Исходная порция: 1 г");
            enter(a,"2");
            find("Было: 1 г. Станет: 2 г.");
            click("Отмена");find("Поправка отменена.");
            enter(a,"3");find("Было: 1 г. Станет: 3 г.");click("Сохранить поправку");
            find("Поправка сохранена.");
            find("Исправленная порция: 3 г");
            var old=a;runOnMainSync(old::finish);waitForIdleSync();a=open();
            find("Исходная порция: 1 г");
            find("Исправленная порция: 3 г");
            var finalActivity=a;
            runOnMainSync(()->check(!finalActivity.review.isEnabled(),"No second first-version correction"));
            out.putString("result","PASS");out.putString("detail","Native cancel leaves original; explicit confirmation preserves original and displays revised recorded portion after reopening");
            finish(Activity.RESULT_OK,out);
        }catch(Exception|AssertionError e){out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,out);}
        finally{if(a!=null){var f=a;runOnMainSync(f::finish);}}
    }
}
