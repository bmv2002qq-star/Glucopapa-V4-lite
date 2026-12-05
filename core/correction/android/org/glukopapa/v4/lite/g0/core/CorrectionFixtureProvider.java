package org.glukopapa.v4.lite.g0.core;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import java.time.Instant;
import java.util.Set;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Port;

/** Debug-only, separately enabled M01 historical VOID operation. No physical treatment action. */
public final class CorrectionFixtureProvider extends ContentProvider {
    static final String GATE="M01_CORRECTION";
    private static final String PROFILE="synthetic-p1";
    private static final Set<String> DETAIL=Set.of("factId","epoch","expectedVersion");
    private static final Set<String> KEY=Set.of("requestId","epoch");
    private static final Set<String> VOID=Set.of("requestId","epoch","factId","owner","kind","expectedVersion","confirmedAt");
    private static final Set<String> REPLACE=Set.of("requestId","epoch","factId","owner","kind","expectedVersion","packet");
    @Override public boolean onCreate(){return true;}
    private static boolean equalNumber(java.math.BigDecimal a,java.math.BigDecimal b){
        return a==null?b==null:b!=null&&a.compareTo(b)==0;
    }
    private static boolean totalsEqual(org.glukopapa.v4.lite.contract.FactCodec.Nutrients a,org.glukopapa.v4.lite.contract.FactCodec.Nutrients b){
        return equalNumber(a.carbsG(),b.carbsG())&&equalNumber(a.proteinG(),b.proteinG())&&
            equalNumber(a.fatG(),b.fatG())&&equalNumber(a.kcal(),b.kcal());
    }
    private static Request replacement(Bundle extras,Key key){
        var decoded=org.glukopapa.v4.lite.wire.FactWire.decodeRequest(extras.getByteArray("packet"));
        if(!(decoded instanceof org.glukopapa.v4.lite.wire.FactWire.Submit p)||
            !key.requestId().equals(p.requestId())||!key.profile().equals(p.profile())||key.epoch()!=p.epoch())
            throw new IllegalArgumentException("Replacement scope");
        Replacement payload;
        if(p.payload() instanceof org.glukopapa.v4.lite.wire.FactWire.MealData meal){
            if(!totalsEqual(meal.meal().totals(),meal.declaredTotals()))throw new IllegalArgumentException("Totals mismatch");
            payload=new Meal(meal.meal());
        }else if(p.payload() instanceof org.glukopapa.v4.lite.wire.FactWire.InjectionData injection)
            payload=new Injection(injection.injection());
        else throw new IllegalArgumentException("Replacement kind");
        return new Request(key,id(extras,"factId"),Actor.valueOf(text(extras,"owner")),Kind.valueOf(text(extras,"kind")),
            number(extras,"expectedVersion"),State.CONFIRMED,p.confirmed(),p.occurred(),payload);
    }
    private static Bundle error(String code){var b=new Bundle();b.putString("status",code);return b;}
    private static String id(Bundle b,String k){
        String v=b.getString(k);
        if(v==null||!v.matches("synthetic-[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException("ID");
        return v;
    }
    private static long number(Bundle b,String k){
        Object v=b.get(k);
        if(!(v instanceof Long n)||n<0||n>9007199254740991L)throw new IllegalArgumentException("Number");
        return n;
    }
    private static String text(Bundle b,String k){
        String v=b.getString(k);
        if(v==null||v.length()>64)throw new IllegalArgumentException("Text");
        return v;
    }
    private static Bundle encode(CorrectionFixtureStore.Result result){
        if(result instanceof CorrectionFixtureStore.Failure e)return error(e.code().name());
        var receipt=((CorrectionFixtureStore.Committed)result).receipt();
        var b=error("COMMITTED");b.putString("requestId",receipt.key().requestId());
        b.putLong("epoch",receipt.key().epoch());b.putString("profile",receipt.key().profile());b.putString("actor",receipt.key().actor().name());
        b.putString("factId",receipt.factId());b.putString("owner",receipt.owner().name());b.putString("kind",receipt.kind().name());
        b.putLong("previousVersion",receipt.previousVersion());b.putLong("version",receipt.version());b.putLong("revision",receipt.revision());
        b.putString("state",receipt.state().name());b.putString("digest",receipt.operationDigest());return b;
    }
    /** Read full current historical payload for a version-pinned editor. Never mutate. */
    private static Bundle detail(android.content.Context context,String arg,Bundle extras){
        final String fact;final long epoch,version;
        try{
            if(arg!=null||extras==null||!extras.keySet().equals(DETAIL))return error("INVALID_INPUT");
            fact=id(extras,"factId");epoch=number(extras,"epoch");version=number(extras,"expectedVersion");
            if(version<1)return error("INVALID_INPUT");
        }catch(RuntimeException e){return error("INVALID_INPUT");}
        try(var db=new TypedFixtureStore(context)){
            var current=new CorrectionFixtureStore(db).current(PROFILE,epoch);
            var row=current.facts().stream().filter(f->f.id().equals(fact)).findFirst().orElse(null);
            if(row==null)return error("NOT_AVAILABLE");
            if(row.version()!=version)return error("CONFLICT");
            var b=error("AVAILABLE");
            b.putString("profile",PROFILE);b.putLong("epoch",epoch);b.putLong("snapshotRevision",current.revision());
            b.putString("factId",fact);b.putString("owner",row.owner().name());b.putString("kind",row.kind().name());
            b.putLong("version",row.version());b.putLong("revision",row.revision());b.putString("state",row.state().name());
            b.putByteArray("packet",CorrectionFixtureStore.encodePayload(PROFILE,epoch,row.occurred(),row.confirmed(),row.payload()));
            return b;
        }catch(UnifiedFixture.EpochChanged e){return error("UNKNOWN_OUTCOME");}
        catch(RuntimeException e){return error("NOT_AVAILABLE");}
    }
    @Override public Bundle call(String method,String arg,Bundle extras){
        var context=java.util.Objects.requireNonNull(getContext());
        synchronized(RegistryState.class){
            context.enforceCallingPermission(TypedFixtureProvider.PERMISSION,"Correction permission denied");
            boolean lookup="lookup-v1".equals(method),read="detail-v1".equals(method),replace="replace-v1".equals(method);
            if(!lookup&&!read&&!replace&&!"void-v1".equals(method))throw new IllegalArgumentException("Unknown correction method");
            if(read)ProbeProvider.authorize(context,Port.READ_SNAPSHOT);
            else ProbeProvider.authorizeCorrection(context,lookup?Port.LOOKUP_RECEIPT:Port.REQUEST_CORRECTION);
            var prefs=context.getSharedPreferences(TypedFixtureProvider.PREFS,0);
            if(!prefs.getBoolean("M01",false)||!prefs.getBoolean(GATE,false))return error("DISABLED");
            if(!context.getDatabasePath(TypedFixtureStore.DB).isFile())return error("NOT_AVAILABLE");
            if(read)return detail(context,arg,extras);
            final Key key;final Request request;
            try{
                if(arg!=null||extras==null||!extras.keySet().equals(lookup?KEY:replace?REPLACE:VOID))return error("INVALID_INPUT");
                key=new Key(PROFILE,Actor.M01,id(extras,"requestId"),number(extras,"epoch"));
                if(lookup)request=null;
                else if(replace)request=replacement(extras,key);
                else{
                    Instant confirmed=Instant.parse(text(extras,"confirmedAt"));
                    if(!confirmed.toString().equals(text(extras,"confirmedAt")))return error("INVALID_INPUT");
                    request=new Request(key,id(extras,"factId"),Actor.valueOf(text(extras,"owner")),Kind.valueOf(text(extras,"kind")),
                        number(extras,"expectedVersion"),State.VOIDED,confirmed,null,null);
                }
            }catch(RuntimeException e){return error("INVALID_INPUT");}
            try(var db=new TypedFixtureStore(context)){
                var store=new CorrectionFixtureStore(db);
                return encode(lookup?store.lookup(Actor.M01,PROFILE,key):store.correct(Actor.M01,PROFILE,request,CorrectionFixtureStore.Fault.NONE));
            }catch(RuntimeException e){return error("UNKNOWN_OUTCOME");}
        }
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
