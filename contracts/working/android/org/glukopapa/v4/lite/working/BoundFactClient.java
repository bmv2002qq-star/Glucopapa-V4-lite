package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.BadParcelableException;
import android.os.Bundle;
import android.os.Looper;
import android.os.RemoteException;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;

/** Only explicitly trial-built modules opt in. No fallback to the legacy port. */
final class BoundFactClient {
    private BoundFactClient(){}
    static boolean enabled(Context c){
        try {
            var info=c.getPackageManager().getApplicationInfo(c.getPackageName(),PackageManager.GET_META_DATA);
            return info.metaData!=null && info.metaData.getBoolean("org.glukopapa.v4.lite.internalAttemptV2");
        }catch(PackageManager.NameNotFoundException e){return false;}
    }
    /** Synchronous TEST transport probe, never a mode switch or grant. */
    static boolean capabilities(Context c,CoreEndpoint e){
        return capabilities(c,e,null);
    }
    static boolean capabilities(Context c,CoreEndpoint e,String session){
        if(session!=null&&!session.matches("[a-f0-9]{32}"))return false;
        var role=switch(c.getPackageName()){
            case "org.glukopapa.v4.lite.m02" -> "M02";
            case "org.glukopapa.v4.lite.m03" -> "M03";
            default -> "";
        };
        if(role.isEmpty() || Looper.myLooper()==Looper.getMainLooper() || !enabled(c)
            || android.os.Build.VERSION.SDK_INT!=36 || !"ranchu".equals(android.os.Build.HARDWARE)
            || !"org.glukopapa.v4.lite.core.attempts".equals(e.authority())
            || !"org.glukopapa.v4.lite.core".equals(e.packageName()))return false;
        var pm=c.getPackageManager();
        try{
            var self=pm.getPackageInfo(c.getPackageName(),0);
            var before=pm.getPackageInfo(e.packageName(),0);
            if(before.applicationInfo==null
                || (before.applicationInfo.flags&android.content.pm.ApplicationInfo.FLAG_TEST_ONLY)==0 || !trusted(pm,e))
                return false;
            var challenge=java.util.UUID.randomUUID().toString().replace("-","");
            var request=new BoundCapabilities.Request(role,self.getLongVersionCode(),before.getLongVersionCode(),challenge);
            try(var ipc=c.getContentResolver().acquireUnstableContentProviderClient(
                new Uri.Builder().scheme("content").authority(e.authority()).build())){
                if(ipc==null||!trusted(pm,e))return false;
                var input=BoundCapabilities.bundle(request);
                if(session!=null)input.putString("session",session);
                var reply=ipc.call(session==null?BoundCapabilities.METHOD:"pair.capabilities.v2",null,input);
                if(session!=null){
                    if(reply==null||!session.equals(reply.getString("session")))return false;
                    reply=new Bundle(reply);reply.remove("session");
                }
                var after=pm.getPackageInfo(e.packageName(),0);
                return trusted(pm,e) && after.applicationInfo!=null
                    && after.applicationInfo.uid==before.applicationInfo.uid
                    && after.lastUpdateTime==before.lastUpdateTime
                    && after.getLongVersionCode()==before.getLongVersionCode()
                    && BoundCapabilities.matches(request,reply);
            }
        }catch(PackageManager.NameNotFoundException|SecurityException|RemoteException|BadParcelableException|IllegalArgumentException e1){
            return false;
        }
    }
    static Draft issue(Context c,CoreEndpoint e,Draft draft) {
        if(draft.proof()!=null)return null;
        var response=call(c,e,draft,"issue.v2",data(draft));
        if(response==null || response.size()!=4 || !"ISSUED".equals(response.getString("code")))return null;
        return draft.checkedProof(response.getString("request"),response.getString("draftDigest"),response.getString("proof"));
    }
    static State offer(Context c,CoreEndpoint e,Draft draft){
        if(draft.proof()==null)return State.RESTART;
        var input=data(draft);attach(input,draft);
        var r=call(c,e,draft,"offer.v2",input);
        if(r==null || r.size()!=1)return State.UNAVAILABLE;
        return switch(r.getString("code","")){
            case "STAGED" -> State.STAGED;case "DENIED" -> State.DENIED;case "INVALID" -> State.INVALID;
            case "BUSY" -> State.BUSY;case "RESTART" -> State.RESTART;default -> State.UNAVAILABLE;
        };
    }
    static Receipt lookup(Context c,CoreEndpoint e,Draft draft){
        if(draft.proof()==null)return Receipt.absent(ReceiptState.RESTART);
        var input=new Bundle();input.putString("profile",draft.profile());attach(input,draft);
        var r=call(c,e,draft,"lookup.v2",input);
        if(r==null)return Receipt.absent(ReceiptState.UNAVAILABLE);
        if(r.size()==1)return Receipt.absent(switch(r.getString("code","")){
            case "NOT_FOUND" -> ReceiptState.NOT_CONFIRMED;case "DENIED" -> ReceiptState.DENIED;
            case "RESTART" -> ReceiptState.RESTART;default -> ReceiptState.UNAVAILABLE;
        });
        String id=r.getString("id"),digest=r.getString("digest");long revision=r.getLong("revision",0);
        if(r.size()!=4 || !"OK".equals(r.getString("code")) ||
            id==null || !id.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}") ||
            digest==null || !digest.matches("[a-f0-9]{64}") || revision<=0 || revision>9_007_199_254_740_991L)
            return Receipt.absent(ReceiptState.UNAVAILABLE);
        return new Receipt(ReceiptState.RECEIPT_FOUND,id,revision,digest);
    }
    private static Bundle data(Draft d){
        var b=new Bundle();b.putString("profile",d.profile());b.putString("kind",d.kind().name());
        b.putString("occurred",d.occurred().toString());b.putByteArray("fact",d.canonicalCopy());return b;
    }
    private static void attach(Bundle b,Draft d){
        b.putString("request",d.requestId());b.putString("draftDigest",d.proof().digest());b.putString("proof",d.proof().tag());
    }
    private static Bundle call(Context c,CoreEndpoint e,Draft d,String method,Bundle request){
        var packageName=d.kind()==Kind.MEAL?"org.glukopapa.v4.lite.m02":"org.glukopapa.v4.lite.m03";
        if(!packageName.equals(c.getPackageName()) || Looper.myLooper()==Looper.getMainLooper()
            || !enabled(c) || !"org.glukopapa.v4.lite.core.attempts".equals(e.authority())
            || !"org.glukopapa.v4.lite.core".equals(e.packageName()))return null;
        try{
            if(!trusted(c.getPackageManager(),e))return null;
            try(var ipc=c.getContentResolver().acquireUnstableContentProviderClient(
                new Uri.Builder().scheme("content").authority(e.authority()).build())){
                if(ipc==null || !trusted(c.getPackageManager(),e))return null;
                var response=ipc.call(method,null,request);
                return trusted(c.getPackageManager(),e)?response:null;
            }
        }catch(SecurityException|RemoteException|BadParcelableException|IllegalArgumentException x){return null;}
    }
}
