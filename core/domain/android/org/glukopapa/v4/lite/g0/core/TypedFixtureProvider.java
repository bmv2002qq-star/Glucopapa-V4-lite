package org.glukopapa.v4.lite.g0.core;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.security.AccessPolicy;
import org.glukopapa.v4.lite.security.AccessPolicy.*;
import org.glukopapa.v4.lite.wire.FactWire;

/** Debug-only, default-off synthetic recording endpoint. No production data. */
public final class TypedFixtureProvider extends ContentProvider {
    static final String PERMISSION="org.glukopapa.v4.lite.g0.core.READ_PROBE";
    static final String CORE="org.glukopapa.v4.lite.g0.core";
    static final String PREFS="g0_typed_gate";
    @Override public boolean onCreate(){return true;}
    private static String signer(PackageInfo p){
        Signature[] s=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
        if(s==null||s.length!=1)throw new SecurityException("Fixture caller denied");
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray()));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private FactService.Caller caller(Context c){
        c.enforceCallingPermission(PERMISSION,"Fixture permission denied");
        int uid=Binder.getCallingUid();
        PackageManager pm=c.getPackageManager();
        String[] packages=pm.getPackagesForUid(uid);
        if(packages==null||packages.length!=1)throw new SecurityException("Fixture caller denied");
        String p=packages[0];
        AccessPolicy.Module module;
        Set<Port> ports;
        if(p.equals("org.glukopapa.v4.lite.g0.m02")){
            module=AccessPolicy.Module.M02;ports=Set.of(Port.SUBMIT_MEAL_FACT,Port.LOOKUP_RECEIPT,Port.EFFECTIVE_SETTINGS);
        }else if(p.equals("org.glukopapa.v4.lite.g0.m03")){
            module=AccessPolicy.Module.M03;ports=Set.of(Port.SUBMIT_INJECTION_FACT,Port.LOOKUP_RECEIPT);
        }else throw new SecurityException("Fixture caller denied");
        try{
            int flags=PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA;
            PackageInfo installed=pm.getPackageInfo(p,flags),own=pm.getPackageInfo(CORE,flags);
            if(installed.applicationInfo==null||installed.applicationInfo.uid!=uid||
               pm.checkSignatures(CORE,p)!=PackageManager.SIGNATURE_MATCH||!signer(own).equals(signer(installed)))
                throw new SecurityException("Fixture caller denied");
            Bundle m=installed.applicationInfo.metaData;
            int min=m==null?-1:m.getInt("glukopapa.apiMin",-1),max=m==null?-1:m.getInt("glukopapa.apiMax",-1);
            boolean enabled=c.getSharedPreferences(PREFS,0).getBoolean(module.name(),false);
            return new FactService.Caller(new Identity(uid,p,signer(installed),Domain.TEST),
                new Registry(module,p,signer(own),Domain.TEST,min,max,enabled,"synthetic-p1",ports));
        }catch(PackageManager.NameNotFoundException e){throw new SecurityException("Fixture caller denied",e);}
    }
    @Override public Bundle call(String method,String arg,Bundle extras){
        Context c=java.util.Objects.requireNonNull(getContext());
        synchronized(RegistryState.class){
            var actor=caller(c);
            if("settings-status-v1".equals(method)){
                var decision=AccessPolicy.check(actor.identity(),actor.registry(),new Request(Port.EFFECTIVE_SETTINGS,Domain.TEST,"synthetic-p1",1));
                if(decision!=AccessPolicy.Decision.ALLOW)return SettingsMetadata.status(decision.name());
                if(arg!=null||extras==null||!extras.isEmpty())return SettingsMetadata.status("INVALID_INPUT");
                return SettingsMetadata.read(c);
            }
            if("recording-epoch-v1".equals(method)){
                if(arg!=null||extras==null||!extras.isEmpty())throw new IllegalArgumentException("Invalid epoch query");
                var out=new Bundle();
                var decision=AccessPolicy.check(actor.identity(),actor.registry(),new Request(Port.LOOKUP_RECEIPT,Domain.TEST,"synthetic-p1",1));
                if(decision!=AccessPolicy.Decision.ALLOW){out.putString("status",decision.name());return out;}
                if(!c.getDatabasePath(TypedFixtureStore.DB).isFile()){out.putString("status","NOT_AVAILABLE");return out;}
                try(var store=new TypedFixtureStore(c)){
                    long epoch=TypedFixtureStore.state(store.getReadableDatabase())[1];
                    if(epoch<0||epoch>9007199254740991L)throw new IllegalStateException("Epoch");
                    out.putString("status","AVAILABLE");out.putString("scope","TEST");out.putString("profile","synthetic-p1");out.putLong("epoch",epoch);return out;
                }
            }
            if(!"exchange-v1".equals(method)||arg!=null||extras==null||extras.size()!=1||!extras.containsKey("packet"))
                throw new IllegalArgumentException("Invalid fixture call");
            Bundle out=new Bundle();
            if(!actor.registry().enabled()){
                out.putByteArray("packet",FactWire.encodeResponse(new FactWire.Error(FactWire.Code.DISABLED)));return out;
            }
            // Do not create fixture database from an external request. Instrumentation initializes it explicitly.
            if(!c.getDatabasePath(TypedFixtureStore.DB).isFile()){
                out.putByteArray("packet",FactWire.encodeResponse(new FactWire.Error(FactWire.Code.NOT_AVAILABLE)));return out;
            }
            byte[] packet=extras.getByteArray("packet");
            try(TypedFixtureStore store=new TypedFixtureStore(c)){
                out.putByteArray("packet",new TypedFixtureTransport(new FactService(store)).exchange(actor,packet));
                return out;
            }
        }
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
