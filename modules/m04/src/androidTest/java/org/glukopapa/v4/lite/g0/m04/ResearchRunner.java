package org.glukopapa.v4.lite.g0.m04;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
public final class ResearchRunner extends Instrumentation{
    private Bundle args;
    @Override public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    static void texts(View v,List<String> result){
        if(v instanceof TextView t)result.add(t.getText().toString());
        if(v instanceof ViewGroup g)for(int j=0;j<g.getChildCount();j++)texts(g.getChildAt(j),result);
    }
    @Override public void onStart(){
        var result=new Bundle();Activity a=null;
        try{
            var c=getTargetContext();
            String numeric=args.getString("goldenNumeric");
            if(numeric!=null){
                result.putString("numericCut",org.glukopapa.v4.lite.research.cobnumeric.CoreSeedNumericalProof.run(c,numeric));
                result.putInt("clientUid",android.os.Process.myUid());
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String paired=args.getString("modelCut");
            if(paired!=null){
                result.putAll(org.glukopapa.v4.lite.research.ModelCutProof.run(c,"COB",paired));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String ui=args.getString("modelInputUi");
            if(ui!=null){
                result.putString("detail",org.glukopapa.v4.lite.research.InputInventoryProof.run(this,c,ui));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String mode=args.getString("modelInput");
            if(mode!=null){
                var request=new Bundle();request.putLong("epoch",0);request.putString("start","2026-01-01T00:00:00Z");request.putString("end","2026-01-01T00:01:00Z");
                var resolver=c.getContentResolver();var uri=android.net.Uri.parse("content://org.glukopapa.v4.lite.g0.core.modelinput");
                if("foreign".equals(mode)){
                    if(c.checkSelfPermission("org.glukopapa.v4.lite.g0.core.READ_TEST_MODEL_INPUT")!=PackageManager.PERMISSION_DENIED)throw new IllegalStateException("Foreign signature granted");
                    try{resolver.call(uri,"inventory-v1",null,request);throw new IllegalStateException("Foreign caller read");}
                    catch(SecurityException expected){}
                    result.putString("detail","foreign signature denied");result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
                }
                var settings=resolver.call(uri,"settings-status-v1",null,new Bundle());
                if(mode.equals("enabled")){
                    if(settings==null||!settings.keySet().equals(java.util.Set.of("status","scope","profile","epoch","revision","settingsVersion","recordStatus","evidence"))||
                       !"UNKNOWN".equals(settings.getString("status"))||!"TEST".equals(settings.getString("scope"))||
                       !"synthetic-p1".equals(settings.getString("profile"))||settings.getLong("epoch")!=0||settings.getLong("revision")!=3||
                       settings.getLong("settingsVersion")!=1||!"RECORDED".equals(settings.getString("recordStatus"))||
                       !"SETTINGS_NOT_PROVEN".equals(settings.getString("evidence")))throw new IllegalStateException("Settings metadata mismatch");
                }else{
                    String expected=mode.equals("disabled")?"DISABLED":"NOT_AVAILABLE";
                    if(settings==null||settings.size()!=1||!expected.equals(settings.getString("status")))throw new IllegalStateException("Settings port denied expected "+expected);
                }
                var b=resolver.call(uri,"inventory-v1",null,request);
                if(b==null)throw new IllegalStateException("Missing response");
                if(mode.equals("enabled")){
                    if(!b.keySet().equals(java.util.Set.of("status","scope","model","profile","epoch","revision","settingsVersion","start","end","reasons","availableCount"))||
                        !"UNKNOWN".equals(b.getString("status"))||!"TEST".equals(b.getString("scope"))||!"COB".equals(b.getString("model"))||
                        !"synthetic-p1".equals(b.getString("profile"))||b.getLong("epoch")!=0||b.getLong("revision")!=3||b.getLong("settingsVersion")!=1||b.getInt("availableCount")!=1||
                        !java.util.Arrays.asList(b.getStringArray("reasons")).containsAll(java.util.List.of("HISTORY_NOT_PROVEN","MODEL_NOT_PROVEN")))throw new IllegalStateException("Bad scoped inventory "+b);
                    request.putString("model","CALC");
                    if(!"INVALID_INPUT".equals(resolver.call(uri,"inventory-v1",null,request).getString("status")))throw new IllegalStateException("Model spoof accepted");
                    request.remove("model");request.putLong("epoch",1);
                    if(!"UNKNOWN_OUTCOME".equals(resolver.call(uri,"inventory-v1",null,request).getString("status")))throw new IllegalStateException("Wrong epoch accepted");
                    result.putString("detail","COB scoped metadata UNKNOWN");
                }else{
                    String expected=mode.equals("disabled")?"DISABLED":"NOT_AVAILABLE";
                    if(b.size()!=1||!expected.equals(b.getString("status")))throw new IllegalStateException("Expected "+expected+" got "+b);
                    result.putString("detail",expected);
                }
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(!"org.glukopapa.v4.lite.g0.m04".equals(c.getPackageName()))throw new IllegalStateException("Wrong package");
            if(c.getPackageManager().checkPermission("org.glukopapa.v4.lite.g0.core.READ_PROBE",c.getPackageName())!=PackageManager.PERMISSION_DENIED)
                throw new IllegalStateException("Unexpected permission");
            for(String uri:new String[]{"content://org.glukopapa.v4.lite.g0.core.probe/marker","content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot-v2"}){
                try(var cursor=c.getContentResolver().query(android.net.Uri.parse(uri),null,null,null,null)){
                    throw new IllegalStateException("Unexpected CORE read");
                }catch(SecurityException expected){}
            }
            a=startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final Activity screen=a;var list=new ArrayList<String>();
            runOnMainSync(()->texts(screen.getWindow().getDecorView(),list));
            if(list.stream().noneMatch(s->s.contains("Статус: UNKNOWN")&&s.contains("Численный результат недоступен")&&s.contains("Не для лечения")))
                throw new IllegalStateException("Missing safe state");
            result.putString("result","PASS");result.putInt("uid",android.os.Process.myUid());
        }catch(Throwable t){result.putString("result","FAIL");result.putString("error",t.toString());}
        finally{if(a!=null){final Activity screen=a;runOnMainSync(screen::finish);}}
        finish("PASS".equals(result.getString("result"))?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
