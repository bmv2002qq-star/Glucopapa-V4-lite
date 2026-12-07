package org.glukopapa.v4.lite.qa.planbound;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.time.Instant;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.Set;

/** Disposable fixture. Calls real ordinary CORE from the actual owner-authorized M02 app UID. */
public final class PlanBoundInstrument extends Instrumentation {
    private static final String M02="org.glukopapa.v4.lite.m02", CORE="org.glukopapa.v4.lite.core";
    private static final String AUTH=CORE+".attempts";
    private static final String PROFILE="local-owner";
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

    private static Bundle draft(String when,byte[] bytes){
        var b=new Bundle();
        b.putString("profile",PROFILE);b.putString("kind","MEAL");
        b.putString("occurred",when);b.putByteArray("fact",bytes);
        return b;
    }

    private static Bundle call(Context m02,String operation,Bundle request){
        var resolved=m02.getPackageManager().resolveContentProvider(AUTH,0);
        require(resolved!=null && CORE.equals(resolved.packageName) && AUTH.equals(resolved.authority)
            && resolved.applicationInfo.uid!=Process.myUid(),"CORE trial provider absent or not separate UID");
        var reply=m02.getContentResolver().call(Uri.parse("content://"+AUTH),operation,null,request);
        require(reply!=null,"null trial response "+operation);
        return reply;
    }

    private static String expectedDigest(String when,byte[] bytes)throws Exception{
        var buf=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(buf)){
            out.writeUTF("GP4:DRAFT:2");out.writeUTF(PROFILE);out.writeUTF("MEAL");out.writeUTF(when);
            out.writeInt(bytes.length);out.write(bytes);
        }
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(buf.toByteArray()));
    }

    @Override public void onStart(){
        var report=new Bundle();
        try{
            Context m02=getTargetContext();
            require(M02.equals(m02.getPackageName()) && Process.myUid()==m02.getApplicationInfo().uid
                && Process.myUid()>=Process.FIRST_APPLICATION_UID,"not actual authorized M02 app process");
            String when=params.getString("occurred","");
            require(Instant.parse(when).toString().equals(when),"fixture time control");
            byte[] linked=meal(true),plain=meal(false);canonical(m02,linked);canonical(m02,plain);
            var denied=call(m02,"issue.v2",draft(when,linked));
            require(denied.keySet().equals(Set.of("code")) && "INVALID".equals(denied.getString("code")),
                "unverified plan link did not return code-only INVALID");
            var allowed=call(m02,"issue.v2",draft(when,plain));
            require(allowed.keySet().equals(Set.of("code","request","draftDigest","proof"))
                && "ISSUED".equals(allowed.getString("code")),"same unlinked draft did not receive exact envelope");
            String req=allowed.getString("request","");
            UUID id=UUID.fromString(req);
            require(id.toString().equals(req) && id.version()==4 && id.variant()==2,"invalid issued request UUID");
            String digest=allowed.getString("draftDigest","");
            String tag=allowed.getString("proof","");
            require(expectedDigest(when,plain).equals(digest) && tag.matches("[0-9a-f]{64}"),"digest or proof invalid");
            var lookup=new Bundle();
            lookup.putString("profile",PROFILE);lookup.putString("request",req);
            lookup.putString("draftDigest",digest);lookup.putString("proof",tag);
            var receipt=call(m02,"lookup.v2",lookup);
            require(receipt.keySet().equals(Set.of("code")) && "NOT_FOUND".equals(receipt.getString("code")),
                "issued proof must not be a committed fact receipt");
            // No offer.v2 call or native confirmation in this proof. No HMAC or UUID in evidence output.
            report.putString("result","PASS");
            report.putString("detail","linked issue INVALID without proof; same unlinked meal ISSUED exact digest, request and proof, no receipt");
            finish(Activity.RESULT_OK,report);
        }catch(Exception|AssertionError e){
            report.putString("result","FAIL");
            report.putString("detail",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,report);
        }
    }
}
