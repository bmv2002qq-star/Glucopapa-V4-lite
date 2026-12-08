package org.glukopapa.v4.lite.research;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Cross-process TEST metadata only. Never promotes inventory into a calculation. */
public final class ModelCutProof {
    private static final Uri PORT=Uri.parse("content://org.glukopapa.v4.lite.g0.core.modelinput");
    private static final Set<String> INVENTORY=Set.of("status","scope","model","profile","epoch","revision",
        "settingsVersion","start","end","reasons","availableCount");
    private static final String START="2026-01-01T00:00:00Z",END="2026-01-01T00:01:00Z";
    private ModelCutProof(){}
    private static Bundle request(long epoch){
        var b=new Bundle();b.putLong("epoch",epoch);b.putString("start",START);b.putString("end",END);return b;
    }
    public static Bundle run(Context target,String model,String mode){
        var resolver=target.getContentResolver();
        var result=new Bundle();
        if("stale".equals(mode)){
            var refusal=resolver.call(PORT,"inventory-v1",null,request(0));
            if(refusal==null||!refusal.keySet().equals(Set.of("status"))||
                !"UNKNOWN_OUTCOME".equals(refusal.getString("status")))throw new IllegalStateException("Old epoch leaked");
            result.putString("cut","STALE_DENIED");return result;
        }
        boolean after="after".equals(mode);
        if(!after&&!"before".equals(mode))throw new IllegalArgumentException("Unsupported proof mode");
        long epoch=after?1:0,revision=after?4:3;
        var b=resolver.call(PORT,"inventory-v1",null,request(epoch));
        if(b==null||!b.keySet().equals(INVENTORY)||!"TEST".equals(b.getString("scope"))||
            !"UNKNOWN".equals(b.getString("status"))||!model.equals(b.getString("model"))||
            !"synthetic-p1".equals(b.getString("profile"))||b.getLong("epoch",-1)!=epoch||
            b.getLong("revision",-1)!=revision||b.getLong("settingsVersion",0)<1||
            !START.equals(b.getString("start"))||!END.equals(b.getString("end"))||
            b.getInt("availableCount",-1)!=1||b.getStringArray("reasons")==null||
            !Arrays.asList(b.getStringArray("reasons")).containsAll(List.of("HISTORY_NOT_PROVEN","MODEL_NOT_PROVEN","SETTINGS_NOT_PROVEN")))
            throw new IllegalStateException("Unexpected TEST inventory: "+b);
        result.putString("cut",String.join("|","TEST","UNKNOWN",b.getString("profile"),
            Long.toString(epoch),Long.toString(revision),Long.toString(b.getLong("settingsVersion")),START,END));
        result.putInt("clientUid",android.os.Process.myUid());
        return result;
    }
}
