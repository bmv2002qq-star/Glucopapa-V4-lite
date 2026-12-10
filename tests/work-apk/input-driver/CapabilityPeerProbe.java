package org.glukopapa.v4.lite.test.inputdriver;

import android.app.Activity;
import android.app.Instrumentation;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

/** Runs with the real M02 or M03 UID, or with the validation driver's mismatched package UID. */
public class CapabilityPeerProbe extends Instrumentation {
    private static final String CORE="org.glukopapa.v4.lite.core";
    private static final String AUTH=CORE+".attempts";
    private static final String M02="org.glukopapa.v4.lite.m02";
    private static final String M03="org.glukopapa.v4.lite.m03";
    private static final String CHALLENGE="1".repeat(32);
    private String corePin,mode,session;
    public static final class WrongPeer extends CapabilityPeerProbe {}
    @Override public void onCreate(Bundle a){super.onCreate(a);corePin=a.getString("core_pin");mode=a.getString("fixture_mode","");session=a.getString("session");start();}
    private static void require(boolean yes,String what){if(!yes)throw new IllegalStateException(what);}
    private static Bundle ask(int generation,String role){
        var b=new Bundle();
        b.putInt("generation",generation);b.putString("challenge",CHALLENGE);b.putString("role",role);
        b.putLong("peerVersion",2);b.putLong("coreVersion",2);return b;
    }
    @Override public void onStart(){
        var out=new Bundle();
        try{
            var ctx=getTargetContext();
            require(Build.VERSION.SDK_INT==36 && "ranchu".equals(Build.HARDWARE),"Disposable emulator only");
            try(var ipc=ctx.getContentResolver().acquireUnstableContentProviderClient(Uri.parse("content://"+AUTH))){
                require(ipc!=null,"Protected fixture service not found");
                if(this instanceof WrongPeer){
                    require(!M03.equals(ctx.getPackageName()) && "DENIED".equals(ipc.call(
                        "capabilities.v2",null,ask(2,"M03")).getString("code")),"Wrong package with M03 signer denied");
                }else if("ordinary-m02".equals(mode)){
                    require(M02.equals(ctx.getPackageName()),"Expected actual ordinary M02 UID");
                    var pm=ctx.getPackageManager();
                    var resolved=pm.getPackageInfo(M02,0);
                    require(resolved.getLongVersionCode()==3,"Expected the same-signer ordinary replacement");
                    var metadata=pm.getApplicationInfo(M02,android.content.pm.PackageManager.GET_META_DATA).metaData;
                    require(metadata==null||!metadata.getBoolean("org.glukopapa.v4.lite.internalAttemptV2"),"Ordinary module does not advertise bound mode");
                    var request=ask(2,"M02");request.putLong("peerVersion",3);
                    require("DENIED".equals(ipc.call("capabilities.v2",null,request).getString("code")),
                        "Same-signer ordinary M02 rejected despite correct role and installed version");
                }else{
                    var role=("m02".equals(mode)||"m02-duplicate".equals(mode))?"M02":"M03";
                    require((role.equals("M02")?M02:M03).equals(ctx.getPackageName())
                        && corePin!=null && corePin.matches("[a-f0-9]{64}"),"Exact role fixture signer setup");
                    var loader=ctx.getClassLoader();
                    var endpoint=loader.loadClass("org.glukopapa.v4.lite.working.WorkingFactProposalClient$CoreEndpoint");
                    var core=endpoint.getConstructor(String.class,String.class,String.class).newInstance(AUTH,CORE,corePin);
                    var client=loader.loadClass("org.glukopapa.v4.lite.working.BoundFactClient")
                        .getDeclaredMethod("capabilities",android.content.Context.class,endpoint);
                    client.setAccessible(true);
                    require(Boolean.TRUE.equals(client.invoke(null,ctx,core)),"Packaged peer client did not accept authenticated transport");
                    if(session!=null){
                        var bound=loader.loadClass("org.glukopapa.v4.lite.working.BoundFactClient")
                            .getDeclaredMethod("capabilities",android.content.Context.class,endpoint,String.class);
                        bound.setAccessible(true);
                        boolean acceptedSession=Boolean.TRUE.equals(bound.invoke(null,ctx,core,session));
                        boolean valid=!"stale".equals(mode)&&!"m02-duplicate".equals(mode);
                        require(acceptedSession==valid,"Unexpected per-session acceptance");
                        out.putString("capability_transport","PASS");finish(Activity.RESULT_OK,out);return;
                    }
                    var accepted=ipc.call("capabilities.v2",null,ask(2,role));
                    require("TRANSPORT_ONLY".equals(accepted.getString("code"))&&role.equals(accepted.getString("role")),
                        "Real Binder response is bound to this peer role");
                    if(role.equals("M03")){
                    var wrongCore=endpoint.getConstructor(String.class,String.class,String.class).newInstance(AUTH,CORE,"0".repeat(64));
                    require(Boolean.FALSE.equals(client.invoke(null,ctx,wrongCore)),"Client trusted an unpinned CORE");
                    require("INVALID".equals(ipc.call("capabilities.v2",null,ask(1,"M03")).getString("code")),"Old generation");
                    require("INVALID".equals(ipc.call("capabilities.v2",null,new Bundle()).getString("code")),"Missing fields");
                    require("DENIED".equals(ipc.call("capabilities.v2",null,ask(2,"M02")).getString("code")),"Wrong role");
                    var mismatchedVersion=ask(2,"M03");mismatchedVersion.putLong("peerVersion",3);
                    require("DENIED".equals(ipc.call("capabilities.v2",null,mismatchedVersion).getString("code")),"Wrong package version");
                    var fresh=ipc.call("capabilities.v2",null,ask(2,"M03"));
                    var parser=loader.loadClass("org.glukopapa.v4.lite.working.BoundCapabilities");
                    var parse=parser.getDeclaredMethod("parse",Bundle.class);parse.setAccessible(true);
                    var request=parse.invoke(null,ask(2,"M03"));
                    var matches=parser.getDeclaredMethod("matches",request.getClass(),Bundle.class);matches.setAccessible(true);
                    require(Boolean.TRUE.equals(matches.invoke(null,request,fresh)),"Current challenge parses");
                    var next=ask(2,"M03");next.putString("challenge","2".repeat(32));
                    require(Boolean.FALSE.equals(matches.invoke(null,parse.invoke(null,next),fresh)),
                        "A real preceding response cannot satisfy the next challenge");
                    }
                    var lookup=new Bundle();lookup.putString("profile","local-owner");
                    require("DENIED".equals(ipc.call("lookup.v2",null,lookup).getString("code")),
                        "Transport proof must not authorize a receipt lookup");
                }
            }
            out.putString("capability_transport","PASS");finish(Activity.RESULT_OK,out);
        }catch(Exception failure){
            out.putString("capability_transport","FAIL");out.putString("reason",failure.toString());finish(Activity.RESULT_CANCELED,out);
        }
    }
}
