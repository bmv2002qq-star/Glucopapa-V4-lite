package org.glukopapa.v4.lite.qa.planlink;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.time.Instant;
import java.util.Set;

/** Disposable fixture. Calls real ordinary CORE from the actual owner-authorized M02 app UID. */
public final class PlanLinkInstrument extends Instrumentation {
    private static final String M02="org.glukopapa.v4.lite.m02", CORE="org.glukopapa.v4.lite.core";
    private static final String NEGATIVE="29250000-0000-4000-8000-000000000001";
    private static final String POSITIVE="29250000-0000-4000-8000-000000000002";
    private Bundle params;
    @Override public void onCreate(Bundle args){super.onCreate(args);params=args;start();}

    private static void require(boolean yes,String why){if(!yes)throw new AssertionError(why);}

    /** Exact V1 fixture wire shape. The sole payload difference is the optional plan reference. */
    private static byte[] meal(boolean withPlan)throws java.io.IOException{
        var buf=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(buf)){
            out.writeByte(1);out.writeByte(1);out.writeByte(withPlan?1:0);
            if(withPlan)out.writeUTF("fixture-plan-not-a-work-fact");
            out.writeInt(1);
            for(String value:ListValues.ROW)out.writeUTF(value);
            out.writeByte(1);out.writeUTF("27");
            for(int i=0;i<4;i++)out.writeByte(0); // unknown, not zero
        }
        return buf.toByteArray();
    }
    private static final class ListValues {
        static final String[] ROW={"fixture-row","FixturePlanLinkMeal","manual","fixture-1","G"};
    }

    /** Use the actual M02 installed codec as an independent canonical-byte round-trip oracle. */
    private static void canonical(Context m02,byte[] bytes)throws Exception{
        var loader=m02.getClassLoader();
        String base="org.glukopapa.v4.lite.working.WorkingFactPayload";
        var codec=Class.forName(base,false,loader);
        var type=Class.forName(base+"$Payload",false,loader);
        var decode=codec.getDeclaredMethod("decode",byte[].class);decode.setAccessible(true);
        var encode=codec.getDeclaredMethod("encode",type);encode.setAccessible(true);
        byte[] observed=(byte[])encode.invoke(null,decode.invoke(null,(Object)bytes));
        require(java.util.Arrays.equals(bytes,observed),"fixture wire not canonical");
    }

    private static Bundle request(String id){
        var b=new Bundle();
        b.putInt("api",1);b.putString("profile","local-owner");b.putString("request",id);
        return b;
    }

    private static String call(Context m02,String authority,String operation,Bundle request){
        var resolved=m02.getPackageManager().resolveContentProvider(authority,0);
        require(resolved!=null && CORE.equals(resolved.packageName) && authority.equals(resolved.authority)
            && resolved.applicationInfo.uid!=Process.myUid(),"CORE provider absent or not separate UID");
        var reply=m02.getContentResolver().call(Uri.parse("content://"+authority),operation,null,request);
        require(reply!=null && reply.keySet().equals(Set.of("code")),"unexpected response shape "+operation);
        return reply.getString("code");
    }

    @Override public void onStart(){
        var report=new Bundle();
        try{
            Context m02=getTargetContext();
            require(M02.equals(m02.getPackageName()) && Process.myUid()==m02.getApplicationInfo().uid
                && Process.myUid()>=Process.FIRST_APPLICATION_UID,"not actual authorized M02 app process");
            String mode=params.getString("mode","");
            require("linked".equals(mode)||"unlinked".equals(mode),"unknown case");
            boolean linked="linked".equals(mode);
            String id=linked?NEGATIVE:POSITIVE;
            String occurred=params.getString("occurred","");
            require(Instant.parse(occurred).toString().equals(occurred),"fixture time control");
            var bytes=meal(linked);canonical(m02,bytes);
            var req=request(id);req.putString("occurred",occurred);req.putByteArray("fact",bytes);
            String result=call(m02,CORE+".offer","offerMeal.v1",req);
            require((linked?"INVALID":"STAGED").equals(result),"unexpected WORK offer result "+result);
            require("NOT_FOUND".equals(call(m02,CORE+".receipts","lookup.v1",request(id))),
                "proposal must not have a committed receipt");
            report.putString("result","PASS");
            report.putString("detail",linked?"canonical plan-linked offer INVALID without receipt":"same canonical meal without plan link STAGED without receipt");
            finish(Activity.RESULT_OK,report);
        }catch(Exception|AssertionError e){
            report.putString("result","FAIL");
            report.putString("detail",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,report);
        }
    }
}
