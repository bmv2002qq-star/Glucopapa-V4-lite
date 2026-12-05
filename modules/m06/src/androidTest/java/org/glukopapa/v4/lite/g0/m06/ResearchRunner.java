package org.glukopapa.v4.lite.g0.m06;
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
            String mode=args.getString("modelInput");
            if(mode!=null){
                var request=new Bundle();request.putLong("epoch",0);request.putString("start","2026-01-01T00:00:00Z");request.putString("end","2026-01-01T00:01:00Z");
                try{c.getContentResolver().call(android.net.Uri.parse("content://org.glukopapa.v4.lite.g0.core.modelinput"),"inventory-v1",null,request);throw new IllegalStateException("M06 read accepted");}catch(SecurityException expected){}
                result.putString("detail","M06 denied");
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(!"org.glukopapa.v4.lite.g0.m06".equals(c.getPackageName()))throw new IllegalStateException("Wrong package");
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
