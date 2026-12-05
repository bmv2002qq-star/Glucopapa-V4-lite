package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.wire.FactWire;

/** Current version-pinned synthetic historical detail. No editing or medical action. */
final class CorrectionDetailClient {
    private static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.g0.core.correction");
    record Detail(String profile,long epoch,long snapshotRevision,String factId,Actor owner,Kind kind,
                  long version,long revision,State state,FactWire.Submit envelope){}
    record Result(String status,Detail detail){}
    static Result read(Context c,String id,long epoch,long version){
        var b=new Bundle();b.putString("factId",id);b.putLong("epoch",epoch);b.putLong("expectedVersion",version);
        var response=c.getContentResolver().call(URI,"detail-v1",null,b);
        if(response==null)throw new IllegalStateException("Detail unavailable");
        String status=response.getString("status","");
        if(!"AVAILABLE".equals(status)){
            if(!java.util.Set.of("DISABLED","NOT_AVAILABLE","INVALID_INPUT","CONFLICT","UNKNOWN_OUTCOME").contains(status))
                throw new IllegalStateException("Unrecognized detail result");
            return new Result(status,null);
        }
        String profile=response.getString("profile");
        long snapshotRev=response.getLong("snapshotRevision",-1),revision=response.getLong("revision",-1);
        Actor owner=Actor.valueOf(response.getString("owner"));Kind kind=Kind.valueOf(response.getString("kind"));
        State state=State.valueOf(response.getString("state"));
        if(!"synthetic-p1".equals(profile)||!id.equals(response.getString("factId"))||epoch!=response.getLong("epoch",-1)||
            version!=response.getLong("version",-1)||version<1||revision<version||snapshotRev<revision||
            snapshotRev>9007199254740991L||(state==State.VOIDED&&version==1)||
            owner!=(kind==Kind.MEAL?Actor.M02:Actor.M03))throw new IllegalStateException("Detail scope");
        var packet=FactWire.decodeRequest(response.getByteArray("packet"));
        if(!(packet instanceof FactWire.Submit envelope)||!profile.equals(envelope.profile())||epoch!=envelope.epoch()||
            !"synthetic-history".equals(envelope.requestId())||
            (kind==Kind.MEAL&&!(envelope.payload() instanceof FactWire.MealData))||
            (kind==Kind.INJECTION&&!(envelope.payload() instanceof FactWire.InjectionData)))
            throw new IllegalStateException("Detail payload");
        return new Result(status,new Detail(profile,epoch,snapshotRev,id,owner,kind,version,revision,state,envelope));
    }
}
