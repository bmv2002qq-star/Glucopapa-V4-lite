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
    private static Bundle rows(Context target,String model,String mode){
        boolean after=mode.equals("rows-after")||mode.equals("rows-mismatch");
        long epoch=after?1:0,revision=mode.equals("rows-after")?4:3;
        var q=request(epoch);q.putLong("revision",revision);q.putLong("settingsVersion",1);
        var b=target.getContentResolver().call(PORT,"fixture-rows-v1",null,q);
        var result=new Bundle();
        String denial=switch(mode){
            case "rows-off" -> "DISABLED";
            case "rows-stale" -> "UNKNOWN_OUTCOME";
            case "rows-mismatch" -> "SNAPSHOT_MISMATCH";
            case "rows-before","rows-after" -> null;
            default -> throw new IllegalArgumentException("Proof mode");
        };
        if(denial!=null){
            if(b==null||!b.keySet().equals(Set.of("status"))||!denial.equals(b.getString("status")))
                throw new IllegalStateException("Fixture rows leaked in "+mode+": "+b);
            result.putString("rowsProof",denial);return result;
        }
        if(b==null|| !b.keySet().equals(Set.of("status","scope","model","profile","epoch","revision","settingsVersion",
            "start","end","coverage","rows"))||!"FIXTURE_ROWS_ONLY".equals(b.getString("status"))||
            !"TEST".equals(b.getString("scope"))||!"UNPROVEN".equals(b.getString("coverage"))||
            !model.equals(b.getString("model"))||!"synthetic-p1".equals(b.getString("profile"))||
            b.getLong("epoch",-1)!=epoch||b.getLong("revision",-1)!=revision||b.getLong("settingsVersion",-1)!=1||
            !START.equals(b.getString("start"))||!END.equals(b.getString("end")))
            throw new IllegalStateException("Fixture packet "+b);
        var list=b.getParcelableArrayList("rows",Bundle.class);
        if(list==null||list.size()!=1)throw new IllegalStateException("Unexpected number of synthetic rows");
        var row=list.get(0);var cob="COB".equals(model);
        if(!row.keySet().equals(Set.of("id","version","revision","occurred","confirmed","quantity","unit"))||
            row.getString("id")==null||row.getLong("version",0)<1||row.getLong("revision",0)<1||
            row.getString("occurred")==null||row.getString("confirmed")==null||
            !(cob?"fixture-g":"fixture-q").equals(row.getString("unit"))||
            !(cob?"0.123456789":"1").equals(row.getString("quantity")))throw new IllegalStateException("Role/status mismatch");
        result.putString("rowsProof",model+"|"+epoch+"|"+revision+"|UNPROVEN");
        return result;
    }
    private static Bundle request(long epoch){
        var b=new Bundle();b.putLong("epoch",epoch);b.putString("start",START);b.putString("end",END);return b;
    }
    public static Bundle run(Context target,String model,String mode){
        if(mode.startsWith("rows-"))return rows(target,model,mode);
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
