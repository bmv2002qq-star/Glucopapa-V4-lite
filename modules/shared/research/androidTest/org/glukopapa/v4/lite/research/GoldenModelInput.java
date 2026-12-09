package org.glukopapa.v4.lite.research;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;

/** Independent closed-world inventory of the exact invented admin seed; not a validation of CORE coverage. */
public final class GoldenModelInput {
    private GoldenModelInput(){}
    public static final Instant SEEDED_TIME=Instant.parse("2026-01-01T00:00:00Z");
    public static final Instant END=SEEDED_TIME.plusSeconds(75);
    public static final Instant START=END.minusSeconds(21600);
    public static final Instant DEADLINE=END.plusSeconds(10);
    public static final String PROFILE="qa-android-model";
    private static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.g0.core.modelinput");
    public record Row(String id,long version,long factRevision,Instant occurred,Instant confirmed,BigDecimal value){}
    public record Input(long epoch,long revision,long settings,String digest,Row row){
        public String label(){return epoch+"|"+revision+"|"+settings+"|"+digest;}
    }
    public static Input load(Context c,String model,String phase)throws Exception{
        boolean after="after".equals(phase);
        if(!after&&!"before".equals(phase))throw new IllegalArgumentException("Unknown synthetic cut");
        long epoch=after?1:0,rev=after?4:3,settings=1;
        var q=new Bundle();q.putLong("epoch",epoch);q.putLong("revision",rev);q.putLong("settingsVersion",settings);
        q.putString("start",START.toString());q.putString("end",END.toString());
        var packet=c.getContentResolver().call(URI,"fixture-rows-v1",null,q);
        if(packet==null||!packet.keySet().equals(Set.of("status","scope","model","profile","epoch","revision","settingsVersion",
            "start","end","coverage","rows"))||!"FIXTURE_ROWS_ONLY".equals(packet.getString("status"))||
            !"TEST".equals(packet.getString("scope"))||!"synthetic-p1".equals(packet.getString("profile"))||
            !model.equals(packet.getString("model"))||packet.getLong("epoch",-1)!=epoch||packet.getLong("revision",-1)!=rev||
            packet.getLong("settingsVersion",-1)!=settings||!START.toString().equals(packet.getString("start"))||
            !END.toString().equals(packet.getString("end"))||!"UNPROVEN".equals(packet.getString("coverage")))
            throw new IllegalStateException("Not the exact TEST seed or coverage was promoted");
        var rows=packet.getParcelableArrayList("rows",Bundle.class);
        if(rows==null||rows.size()!=1)throw new IllegalStateException("Seed must contain exactly one row per role");
        var b=rows.get(0);
        boolean cob="COB".equals(model);
        if(!b.keySet().equals(Set.of("id","version","revision","occurred","confirmed","quantity","unit"))||
           !(cob?"fixture-g":"fixture-q").equals(b.getString("unit"))||
           !(cob?"0.123456789":"1").equals(b.getString("quantity"))||
           !SEEDED_TIME.toString().equals(b.getString("occurred"))||!SEEDED_TIME.toString().equals(b.getString("confirmed"))||
           b.getLong("version",0)<1||b.getLong("revision",0)<1||b.getLong("revision",0)>rev||b.getString("id")==null)
            throw new IllegalStateException("Unexpected synthetic row or quantity");
        // A host test identity for the fixed seeded corpus, not an authenticated DATA digest.
        var payload=String.join("|","golden-seed-v1",PROFILE,Long.toString(epoch),Long.toString(rev),
            Long.toString(settings),START.toString(),END.toString());
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));
        return new Input(epoch,rev,settings,digest,new Row(b.getString("id"),b.getLong("version"),b.getLong("revision"),
            Instant.parse(b.getString("occurred")),Instant.parse(b.getString("confirmed")),new BigDecimal(b.getString("quantity"))));
    }
}
