package org.glukopapa.v4.lite.recording;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import org.glukopapa.v4.lite.wire.FactWire;

/** Debug-only adapter. No automatic submission on restart. */
public final class FixtureIpcClient {
    private final Context context;
    public FixtureIpcClient(Context c){context=c;}
    public long currentEpoch(){
        Bundle result=context.getContentResolver().call(Uri.parse("content://org.glukopapa.v4.lite.g0.core.typed"),"recording-epoch-v1",null,new Bundle());
        if(result==null||!result.keySet().equals(java.util.Set.of("status","scope","profile","epoch"))||
            !"AVAILABLE".equals(result.get("status"))||!"TEST".equals(result.get("scope"))||!"synthetic-p1".equals(result.get("profile"))||
            !(result.get("epoch") instanceof Long epoch)||epoch<0||epoch>9007199254740991L)
            throw new IllegalStateException("Recording epoch unavailable");
        return epoch;
    }
    public FactWire.Response exchange(FactWire.Request r){
        return exchangeBytes(FactWire.encodeRequest(r));
    }
    public FactWire.Response exchangeBytes(byte[] packet){
        Bundle b=new Bundle();b.putByteArray("packet",packet);
        Bundle result=context.getContentResolver().call(Uri.parse("content://org.glukopapa.v4.lite.g0.core.typed"),"exchange-v1",null,b);
        if(result==null||result.size()!=1||!result.containsKey("packet"))throw new IllegalStateException("Missing response");
        return FactWire.decodeResponse(result.getByteArray("packet"));
    }
}
