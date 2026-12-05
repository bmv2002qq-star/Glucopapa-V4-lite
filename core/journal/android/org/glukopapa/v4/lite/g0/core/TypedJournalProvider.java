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
    private static final String PROFILE="synthetic-p1";
    record Row(long revision,Object[] values){}
    static String decimal(BigDecimal n){return n==null?null:n.toPlainString();}
    @Override public boolean onCreate(){return true;}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        synchronized(RegistryState.class){
            var context=Objects.requireNonNull(getContext());
            ProbeProvider.authorize(context,AccessPolicy.Port.READ_SNAPSHOT);
            if(!URI.equals(uri.toString())||projection!=null||selection!=null||args!=null||sort!=null)
                throw new IllegalArgumentException("Unknown typed journal query");
            if(!context.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean("M01",false))
                throw new SecurityException("Typed journal disabled");
            if(!context.getDatabasePath(TypedFixtureStore.DB).isFile())throw new IllegalStateException("Fixture absent");
            try(var store=new TypedFixtureStore(context)){
                long epoch=TypedFixtureStore.state(store.getReadableDatabase())[1];
                // Legacy IPC has no VOIDED state. Fail closed, rather than publish stale facts.
                var current=new CorrectionFixtureStore(store).current(PROFILE,epoch);
                if(current.facts().stream().anyMatch(f->f.version()!=1))
                    throw new IllegalStateException("State-aware journal contract required");
                var snapshot=new UnifiedFixture(store).snapshot(PROFILE,epoch);
                if(snapshot.revision()!=current.revision())throw new IllegalStateException("Journal changed during projection");
                Instant asOf=Instant.now();
                var rows=new ArrayList<Row>();
                for(var f:snapshot.facts()){
                    var m=f.meal();var i=f.injection();
                    rows.add(new Row(f.revision(),new Object[]{f.id(),PROFILE,f.owner(),f.kind(),f.version(),f.occurred().toString(),f.revision(),
                        m==null?null:decimal(m.totals().carbsG()),i==null?null:i.insulinClass().name(),
                        i==null?null:decimal(i.recordedUnits()),i==null?null:i.mealFactId(),null,null,null,null}));
                }
                for(var entry:snapshot.cgm()){
                    var r=entry.reading();
                    String id="synthetic-cgm:"+r.key().sourceId()+":"+r.key().eventId();
                    rows.add(new Row(entry.revision(),new Object[]{id,PROFILE,"M00","CGM",1L,r.raw().measured().toString(),entry.revision(),
                        null,null,null,null,decimal(r.normalizedMmolL()),r.quality().name(),
                        CgmIntake.freshness(r,asOf,Duration.ofMinutes(5)).name(),r.key().sourceId()}));
                }
                rows.sort(Comparator.comparingLong(Row::revision));
                var out=new MatrixCursor(new String[]{"id","profile","owner","kind","version","occurred","revision","carbs","insulin_class","recorded_units","meal_id","normalized_mmol_l","quality","freshness","source"});
                for(Row row:rows)out.addRow(row.values());
                Bundle extras=new Bundle();
                extras.putString("profile",PROFILE);extras.putLong("revision",snapshot.revision());extras.putLong("epoch",snapshot.epoch());
                extras.putString("asOfUtc",asOf.toString());
                extras.putBoolean("selectionComplete",true);extras.putBoolean("transferComplete",true);
                extras.putString("realHistoryStatus","NOT_PROVEN");
                out.setExtras(extras);return out;
            }
        }
    }
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
