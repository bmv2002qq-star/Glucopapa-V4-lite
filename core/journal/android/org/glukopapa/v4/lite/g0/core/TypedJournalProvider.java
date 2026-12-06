package org.glukopapa.v4.lite.g0.core;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.security.AccessPolicy;

/** Debug-only projection of one transactionally consistent synthetic snapshot. */
public final class TypedJournalProvider extends ContentProvider {
    static final String URI="content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot";
    static final String URI_V2=URI+"-v2";
    static final String URI_V3=URI+"-v3";
    private final JournalPageSession pages=new JournalPageSession();
    private final JournalChangeIndex changes=new JournalChangeIndex();
    private static final String PROFILE="synthetic-p1";
    record Row(long revision,Object[] values){}
    static String decimal(BigDecimal n){return n==null?null:n.toPlainString();}
    @Override public boolean onCreate(){return true;}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        synchronized(RegistryState.class){
            var context=Objects.requireNonNull(getContext());
            var installed=ProbeProvider.authorize(context,AccessPolicy.Port.READ_SNAPSHOT);
            if(JournalChangeIndex.URI.equals(uri.buildUpon().clearQuery().build().toString())){
                if(projection!=null||selection!=null||args!=null||sort!=null)throw new IllegalArgumentException("Change query shape");
                ProbeProvider.authorize(context,AccessPolicy.Port.READ_CHANGES);
                ProbeProvider.authorize(context,AccessPolicy.Port.READ_PAGE);
                if(!context.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean("M01",false))
                    throw new SecurityException("Typed journal disabled");
                if(!context.getDatabasePath(TypedFixtureStore.DB).isFile())throw new IllegalStateException("Fixture absent");
                String authority=RegistryState.generation(context)+":"+installed.firstInstallTime+":"+installed.lastUpdateTime+":"+installed.getLongVersionCode();
                try(var store=new TypedFixtureStore(context)){
                    return changes.read(store,uri,android.os.Binder.getCallingUid(),PROFILE,authority);
                }
            }
            boolean v2=URI_V2.equals(uri.toString());
            boolean v3=URI_V3.equals(uri.buildUpon().clearQuery().build().toString());
            if((!v2&&!v3&&!URI.equals(uri.toString()))||projection!=null||selection!=null||args!=null||sort!=null)
                throw new IllegalArgumentException("Unknown typed journal query");
            int uid=android.os.Binder.getCallingUid(),limit=0;
            String token=null;
            if(v3){
                ProbeProvider.authorize(context,AccessPolicy.Port.READ_PAGE);
                var names=uri.getQueryParameterNames();
                if(names.equals(Set.of("limit"))&&uri.getQueryParameters("limit").size()==1){
                    String raw=uri.getQueryParameter("limit");
                    if(raw==null||!raw.matches("[1-9][0-9]{0,2}"))throw new IllegalArgumentException("Page size");
                    limit=Integer.parseInt(raw);
                    if(limit>500)throw new IllegalArgumentException("Page size");
                }else if(names.equals(Set.of("cursor"))&&uri.getQueryParameters("cursor").size()==1){
                    token=uri.getQueryParameter("cursor");
                    if(token==null||!token.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Page cursor");
                }else throw new IllegalArgumentException("Page query");
            }
            if(!context.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean("M01",false))
                throw new SecurityException("Typed journal disabled");
            if(!context.getDatabasePath(TypedFixtureStore.DB).isFile())throw new IllegalStateException("Fixture absent");
            try(var store=new TypedFixtureStore(context)){
                long epoch=TypedFixtureStore.state(store.getReadableDatabase())[1];
                var snapshot=new CorrectionFixtureStore(store).current(PROFILE,epoch);
                if(!v2&&!v3&&snapshot.facts().stream().anyMatch(f->f.version()!=1))
                    throw new IllegalStateException("State-aware journal contract required");
                Instant asOf=Instant.now();
                JournalPageSession.Position pos=null;
                if(v3){
                    String authority=RegistryState.generation(context)+":"+installed.firstInstallTime+":"+installed.lastUpdateTime+":"+installed.getLongVersionCode();
                    pos=token==null?pages.start(uid,PROFILE,authority,snapshot.epoch(),snapshot.revision(),asOf,limit):
                        pages.resume(token,uid,PROFILE,authority,snapshot.epoch(),snapshot.revision());
                    asOf=pos.asOf();
                }
                var rows=new ArrayList<Row>();
                for(var f:snapshot.facts()){
                    var m=f.payload() instanceof org.glukopapa.v4.lite.correction.CorrectionCodec.Meal x?x.payload():null;
                    var i=f.payload() instanceof org.glukopapa.v4.lite.correction.CorrectionCodec.Injection x?x.payload():null;
                    rows.add(new Row(f.revision(),new Object[]{f.id(),PROFILE,f.owner(),f.kind(),f.version(),f.occurred().toString(),f.revision(),
                        m==null?null:decimal(m.totals().carbsG()),i==null?null:i.insulinClass().name(),
                        i==null?null:decimal(i.recordedUnits()),i==null?null:i.mealFactId(),null,null,null,null,f.state().name()}));
                }
                for(var entry:snapshot.cgm()){
                    var r=entry.reading();
                    String id="synthetic-cgm:"+r.key().sourceId()+":"+r.key().eventId();
                    rows.add(new Row(entry.revision(),new Object[]{id,PROFILE,"M00","CGM",1L,r.raw().measured().toString(),entry.revision(),
                        null,null,null,null,decimal(r.normalizedMmolL()),r.quality().name(),
                        CgmIntake.freshness(r,asOf,Duration.ofMinutes(5)).name(),r.key().sourceId(),"CONFIRMED"}));
                }
                rows.sort(Comparator.comparingLong(Row::revision));
                String[] columns={"id","profile","owner","kind","version","occurred","revision","carbs","insulin_class","recorded_units","meal_id","normalized_mmol_l","quality","freshness","source","state"};
                var out=new MatrixCursor(v2||v3?columns:Arrays.copyOf(columns,15));
                int offset=v3?pos.offset():0;
                if(offset>rows.size())throw new IllegalStateException("Page position");
                int end=v3?Math.min(rows.size(),offset+pos.limit()):rows.size();
                for(int idx=offset;idx<end;idx++){
                    Row row=rows.get(idx);out.addRow(v2||v3?row.values():Arrays.copyOf(row.values(),15));
                }
                Bundle extras=new Bundle();
                if(v2||v3)extras.putInt("schemaVersion",v3?3:2);
                extras.putString("profile",PROFILE);extras.putLong("revision",snapshot.revision());extras.putLong("epoch",snapshot.epoch());
                extras.putString("asOfUtc",asOf.toString());
                extras.putBoolean("selectionComplete",true);extras.putBoolean("transferComplete",end==rows.size());
                if(v3){
                    extras.putInt("pageSize",pos.limit());extras.putInt("offset",offset);
                    extras.putString("nextCursor",end==rows.size()?null:pages.next(pos,end));
                }
                extras.putString("realHistoryStatus","NOT_PROVEN");
                out.setExtras(extras);return out;
            }
        }
    }
    /** Read-only freshness acknowledgement; not a delta feed or proof of real history. */
    @Override public Bundle call(String method,String arg,Bundle extras){
        synchronized(RegistryState.class){
            var context=Objects.requireNonNull(getContext());
            ProbeProvider.authorize(context,AccessPolicy.Port.READ_SNAPSHOT);
            ProbeProvider.authorize(context,AccessPolicy.Port.READ_CHANGES);
            if(!context.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean("M01",false))
                throw new SecurityException("Typed journal disabled");
            if(!"revision-status-v1".equals(method)||arg!=null||extras==null||
               !extras.keySet().equals(Set.of("epoch","revision"))||
               !(extras.get("epoch") instanceof Long epoch)||epoch<0||epoch>9007199254740991L||
               !(extras.get("revision") instanceof Long revision)||revision<0||revision>9007199254740991L)
                throw new IllegalArgumentException("Invalid revision status request");
            var out=new Bundle();
            if(!context.getDatabasePath(TypedFixtureStore.DB).isFile()){
                out.putString("status","NOT_AVAILABLE");return out;
            }
            try(var store=new TypedFixtureStore(context)){
                long[] stamp=TypedFixtureStore.state(store.getReadableDatabase());
                if(stamp[0]<0||stamp[1]<0||stamp[0]>9007199254740991L||stamp[1]>9007199254740991L)
                    throw new IllegalStateException("Invalid current stamp");
                // A different epoch never authorizes reuse of previous-generation rows.
                out.putString("status",stamp[1]!=epoch?"RESTORE_CHANGED":stamp[0]==revision?"UNCHANGED":
                    stamp[0]>revision?"REFRESH_REQUIRED":"INVALID_CHECKPOINT");
                return out;
            }
        }
    }
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
