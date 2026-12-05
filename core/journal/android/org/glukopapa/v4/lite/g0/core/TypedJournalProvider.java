package org.glukopapa.v4.lite.g0.core;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.security.AccessPolicy;

/** Debug-only, bounded, consistent snapshot of the typed synthetic fact fixture.
 * No real journal, no writes, no arbitrary projections or caller-selected scope.
 */
public final class TypedJournalProvider extends ContentProvider {
    static final String URI="content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot";
    private static final String PROFILE="synthetic-p1";
    static final int MAX_ROWS=500;
    @Override public boolean onCreate(){return true;}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        synchronized(RegistryState.class){
            var context=java.util.Objects.requireNonNull(getContext());
            ProbeProvider.authorize(context,AccessPolicy.Port.READ_SNAPSHOT);
            if(!URI.equals(uri.toString())||projection!=null||selection!=null||args!=null||sort!=null)
                throw new IllegalArgumentException("Unknown typed journal query");
            if(!context.getSharedPreferences(TypedFixtureProvider.PREFS,0).getBoolean("M01",false))
                throw new SecurityException("Typed journal disabled");
            if(!context.getDatabasePath(TypedFixtureStore.DB).isFile())
                throw new IllegalStateException("Fixture absent");
            try(var store=new TypedFixtureStore(context)){
                var db=store.getReadableDatabase();db.beginTransaction();
                try{
                    long revision,epoch;
                    try(Cursor state=db.rawQuery("SELECT revision,epoch FROM state WHERE id=1",null)){
                        if(!state.moveToFirst())throw new IllegalStateException("Missing state");
                        revision=state.getLong(0);epoch=state.getLong(1);
                    }
                    var out=new MatrixCursor(new String[]{"id","profile","owner","kind","version","occurred","revision","carbs","insulin_class","recorded_units","meal_id"});
                    try(Cursor rows=db.rawQuery("SELECT f.id,f.owner,f.kind,f.version,f.occurred,f.revision,i.insulin_class,i.recorded_units,i.meal_id FROM fact f LEFT JOIN injection i ON f.profile=i.profile AND f.id=i.id WHERE f.profile=? AND f.epoch=? ORDER BY f.revision LIMIT ?",
                        new String[]{PROFILE,Long.toString(epoch),Integer.toString(MAX_ROWS+1)})){
                        while(rows.moveToNext()){
                            if(out.getCount()>=MAX_ROWS)throw new IllegalStateException("Snapshot limit; use paging");
                            String id=rows.getString(0),owner=rows.getString(1),kind=rows.getString(2),carbs=null;
                            if("MEAL".equals(kind)){
                                if(!"M02".equals(owner))throw new IllegalStateException("Wrong meal owner");
                                BigDecimal total=BigDecimal.ZERO;boolean known=true;int count=0;
                                try(Cursor lines=db.rawQuery("SELECT carbs FROM meal_line WHERE profile=? AND id=? ORDER BY row_id",new String[]{PROFILE,id})){
                                    while(lines.moveToNext()){count++;if(lines.isNull(0))known=false;else total=total.add(new BigDecimal(lines.getString(0)));}
                                }
                                if(count==0)throw new IllegalStateException("Missing meal lines");
                                carbs=known?total.stripTrailingZeros().toPlainString():null;
                            }else if(!"INJECTION".equals(kind)||!"M03".equals(owner)||rows.isNull(6)||rows.isNull(7))
                                throw new IllegalStateException("Missing typed payload");
                            out.addRow(new Object[]{id,PROFILE,owner,kind,rows.getLong(3),rows.getString(4),rows.getLong(5),carbs,rows.getString(6),rows.getString(7),rows.getString(8)});
                        }
                    }
                    Bundle extras=new Bundle();
                    extras.putString("profile",PROFILE);extras.putLong("revision",revision);extras.putLong("epoch",epoch);
                    extras.putBoolean("selectionComplete",true);extras.putBoolean("transferComplete",true);
                    extras.putString("realHistoryStatus","NOT_PROVEN");
                    out.setExtras(extras);
                    db.setTransactionSuccessful();return out;
                }finally{db.endTransaction();}
            }
        }
    }
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
