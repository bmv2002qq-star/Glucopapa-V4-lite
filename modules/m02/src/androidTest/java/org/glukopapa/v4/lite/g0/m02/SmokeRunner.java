package org.glukopapa.v4.lite.g0.m02;
import android.app.Activity;
import android.app.Instrumentation;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
public final class SmokeRunner extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle args){super.onCreate(args);this.args=args;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            var context=getTargetContext();
            String epoch=args.getString("recordEpoch");
            if(epoch!=null){
                result.putString("detail",org.glukopapa.v4.lite.recording.RecordingEpochProof.run(context,"M02",epoch));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("plateEdit"))){
                result.putString("detail",PlateEditorProof.run(this,context));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String catalog=args.getString("catalog");
            if(catalog!=null){
                result.putString("detail",CatalogStoreProof.run(context,catalog));
                result.putInt("pid",android.os.Process.myPid());result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("recordUi"))){
                result.putString("detail",org.glukopapa.v4.lite.recording.RecordingUiProof.run(this,context,"M02",args.getString("link")));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String mode=args.getString("typed");
            if(mode!=null){
                result.putString("detail",org.glukopapa.v4.lite.recording.FixtureClientProof.run(context,"M02",mode,args.getString("link")));
                result.putString("result","PASS");
                result.putInt("pid",android.os.Process.myPid());
                finish(Activity.RESULT_OK,result);return;
            }
            if(!context.getPackageName().equals("org.glukopapa.v4.lite.g0.m02"))throw new IllegalStateException("Wrong package");
            if(context.getPackageManager().checkPermission("org.glukopapa.v4.lite.g0.core.READ_PROBE",context.getPackageName())!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                throw new IllegalStateException("Same-signer test permission not granted");
            for(String uri:new String[]{"content://org.glukopapa.v4.lite.g0.core.probe/marker","content://org.glukopapa.v4.lite.g0.core.synthetic/changes"}){
                try(Cursor cursor=context.getContentResolver().query(Uri.parse(uri),null,null,null,null)){
                    throw new IllegalStateException("Unexpected M01 endpoint access");
                }catch(SecurityException expected){}
            }
            result.putString("result","PASS");
            result.putInt("uid",android.os.Process.myUid());
            finish(Activity.RESULT_OK,result);
        }catch(Throwable t){
            result.putString("result","FAIL");result.putString("reason",t.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
