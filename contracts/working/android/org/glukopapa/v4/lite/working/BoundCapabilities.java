package org.glukopapa.v4.lite.working;

import android.os.Bundle;
import java.util.Set;

/** Generation-bound read-only transport attestation, not an owner, attempt or restore grant. */
final class BoundCapabilities {
    static final String METHOD="capabilities.v2";
    private static final int GENERATION=2;
    private static final Set<String> ASK=Set.of("generation","challenge","role","peerVersion","coreVersion");
    private static final Set<String> REPLY=Set.of("code","generation","challenge","role","peerVersion","coreVersion");
    private BoundCapabilities(){}
    record Request(String role,long peerVersion,long coreVersion,String challenge){
        Request{
            if(("M02".equals(role)||"M03".equals(role)) && peerVersion>=2 && coreVersion>=2
                && challenge!=null && challenge.matches("[a-f0-9]{32}")){
                // Complete request. Do not accept skewed generations or coercible types.
            }else throw new IllegalArgumentException("Invalid capability request");
        }
    }
    static Bundle bundle(Request r){
        var b=new Bundle();b.putInt("generation",GENERATION);b.putString("role",r.role());
        b.putString("challenge",r.challenge());b.putLong("peerVersion",r.peerVersion());
        b.putLong("coreVersion",r.coreVersion());return b;
    }
    static Request parse(Bundle b){
        return b!=null&&b.keySet().equals(ASK)?fields(b):null;
    }
    private static Request fields(Bundle b){
        if(!(b.get("generation") instanceof Integer generation)||generation!=GENERATION
            || !(b.get("challenge") instanceof String challenge)||!(b.get("role") instanceof String role)
            || !(b.get("peerVersion") instanceof Long peer)||!(b.get("coreVersion") instanceof Long core))return null;
        try{return new Request(role,peer,core,challenge);}
        catch(IllegalArgumentException invalid){return null;}
    }
    static Bundle reply(Request r){
        var b=bundle(r);b.putString("code","TRANSPORT_ONLY");return b;
    }
    static boolean matches(Request request,Bundle reply){
        return request!=null&&reply!=null&&reply.keySet().equals(REPLY)
            && "TRANSPORT_ONLY".equals(reply.get("code"))&&request.equals(fields(reply));
    }
}
