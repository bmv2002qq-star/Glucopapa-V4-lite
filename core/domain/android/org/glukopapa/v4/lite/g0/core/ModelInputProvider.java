package org.glukopapa.v4.lite.g0.core;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.time.*;
import java.util.*;
import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.contract.Probe;
/** Debug-only, least privilege TEST inventory; staged synthetic amounts are separate, never model results. */
public final class ModelInputProvider extends ContentProvider {
    static final String PERMISSION="org.glukopapa.v4.lite.g0.core.READ_TEST_MODEL_INPUT";
    static final String PROFILE="synthetic-p1";
    static final String ROWS_GATE="MODEL_TEST_ROWS";
    @Override public boolean onCreate(){return true;}
    private static ResultStamp.Model caller(Context c){
        c.enforceCallingPermission(PERMISSION,"Model input permission denied");
        var pm=c.getPackageManager();int uid=Binder.getCallingUid();
        String[] packages=pm.getPackagesForUid(uid);
        if(packages==null||packages.length!=1)throw new SecurityException("Model caller denied");
        String pkg=packages[0];
        var model=switch(pkg){
            case "org.glukopapa.v4.lite.g0.m04"->ResultStamp.Model.COB;
            case "org.glukopapa.v4.lite.g0.m05"->ResultStamp.Model.IOB;
            default->throw new SecurityException("Model caller denied");
        };
        try{
            int flags=PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA;
            var own=pm.getPackageInfo(Probe.CORE,flags);var actual=pm.getPackageInfo(pkg,flags);
            var a=own.signingInfo==null?null:own.signingInfo.getApkContentsSigners();
            var b=actual.signingInfo==null?null:actual.signingInfo.getApkContentsSigners();
            if(a==null||b==null||a.length!=1||b.length!=1||!Arrays.equals(a,b)||actual.applicationInfo==null||actual.applicationInfo.uid!=uid)
                throw new SecurityException("Model caller denied");
            Bundle m=actual.applicationInfo.metaData;
            if(m==null||!Probe.compatible(m.getInt(Probe.META_MIN,-1),m.getInt(Probe.META_MAX,-1)))throw new SecurityException("Model caller denied");
            return model;
        }catch(PackageManager.NameNotFoundException e){throw new SecurityException("Model caller denied",e);}
    }
    private static Bundle status(String s){var b=new Bundle();b.putString("status",s);return b;}
    private static Instant instant(Bundle b,String k){
        Object x=b.get(k);
        if(!(x instanceof String s)||s.length()>40)throw new IllegalArgumentException("Time");
        Instant t=Instant.parse(s);if(!t.toString().equals(s))throw new IllegalArgumentException("Canonical time");return t;
    }
    @Override public Bundle call(String method,String arg,Bundle extras){
        Context c=Objects.requireNonNull(getContext());
        synchronized(RegistryState.class){
            var model=caller(c);
            if("settings-status-v1".equals(method)){
                if(!c.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean(model==ResultStamp.Model.COB?"M04_INPUT":"M05_INPUT",false))
                    return SettingsMetadata.status("DISABLED");
                if(arg!=null||extras==null||!extras.isEmpty())return SettingsMetadata.status("INVALID_INPUT");
                return SettingsMetadata.read(c);
            }
            boolean current="inventory-current-v1".equals(method);
            boolean rows="fixture-rows-v1".equals(method);
            if((!rows&&!current&&!"inventory-v1".equals(method))||arg!=null||extras==null||
               !extras.keySet().equals(current?Set.of("start","end"):rows?Set.of("epoch","revision","settingsVersion","start","end"):
                    Set.of("epoch","start","end")))return status("INVALID_INPUT");
            if(!c.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean(model==ResultStamp.Model.COB?"M04_INPUT":"M05_INPUT",false))return status("DISABLED");
            if(rows&&!c.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean(ROWS_GATE,false))return status("DISABLED");
            if(!c.getDatabasePath(TypedFixtureStore.DB).isFile())return status("NOT_AVAILABLE");
            final long epoch;final Instant start,end,now=Instant.now();
            try{
                if(current)epoch=-1;
                else{
                    Object e=extras.get("epoch");
                    if(!(e instanceof Long n)||n<0||n>9007199254740991L)throw new IllegalArgumentException("Epoch");
                    epoch=n;
                }
                if(rows&&(!(extras.get("revision") instanceof Long rev)||rev<1||rev>9007199254740991L||
                   !(extras.get("settingsVersion") instanceof Long ver)||ver<1||ver>9007199254740991L))
                    throw new IllegalArgumentException("Fixture revision");
                start=instant(extras,"start");end=instant(extras,"end");
                if(!start.isBefore(end)||end.isAfter(now)||Duration.between(start,end).compareTo(Duration.ofDays(7))>0)throw new IllegalArgumentException("Period");
            }catch(RuntimeException e){return status("INVALID_INPUT");}
            try(var store=new TypedFixtureStore(c)){
                // Registry lock also serializes fixture restore; stale explicit epochs remain rejected.
                long actualEpoch=current?TypedFixtureStore.state(store.getReadableDatabase())[1]:epoch;
                if(rows)return fixturePacket(store,model,actualEpoch,start,end,now,extras);
                var input=ModelInputFixture.read(store,model,PROFILE,actualEpoch,start,end,now);
                // Bounded metadata only; no payloads, medication, glucose, numeric settings or results.
                Bundle out=status("UNKNOWN");out.putString("scope","TEST");out.putString("model",model.name());
                out.putString("profile",PROFILE);out.putLong("epoch",input.epoch());out.putLong("revision",input.revision());
                out.putLong("settingsVersion",input.settingsVersion());out.putString("start",start.toString());out.putString("end",end.toString());
                out.putStringArray("reasons",input.reasons().stream().map(Enum::name).toArray(String[]::new));
                out.putInt("availableCount",input.available().size());
                return out;
            }catch(UnifiedFixture.EpochChanged e){return status("UNKNOWN_OUTCOME");}
            catch(RuntimeException e){return status("NOT_AVAILABLE");}
        }
    }
    private static Bundle fixturePacket(TypedFixtureStore store,ResultStamp.Model model,long epoch,
                                        Instant start,Instant end,Instant now,Bundle expected){
        var p=ModelInputFixture.fixtureRows(store,model,PROFILE,epoch,start,end,now);var m=p.metadata();
        if(m.revision()!=expected.getLong("revision")||m.settingsVersion()!=expected.getLong("settingsVersion"))
            return status("SNAPSHOT_MISMATCH");
        if(p.rows().isEmpty())return status("NOT_AVAILABLE");
        Bundle out=status("FIXTURE_ROWS_ONLY");
        out.putString("scope","TEST");out.putString("model",model.name());out.putString("profile",m.profile());
        out.putLong("epoch",m.epoch());out.putLong("revision",m.revision());out.putLong("settingsVersion",m.settingsVersion());
        out.putString("start",m.start().toString());out.putString("end",m.end().toString());
        out.putString("coverage","UNPROVEN");
        var rows=new java.util.ArrayList<Bundle>();
        for(var row:p.rows()){
            var item=new Bundle();
            item.putString("id",row.id());item.putLong("version",row.version());item.putLong("revision",row.revision());
            item.putString("occurred",row.occurred().toString());item.putString("confirmed",row.confirmed().toString());
            item.putString("quantity",row.quantity());item.putString("unit",row.unit());
            rows.add(item);
        }
        out.putParcelableArrayList("rows",rows);
        return out;
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
