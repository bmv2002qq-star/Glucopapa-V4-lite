package org.glukopapa.v4.lite.g0.core;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.SystemClock;
import org.glukopapa.v4.lite.security.AccessPolicy;

/** Debug-only transport of pre-seeded synthetic rows. Never a clinical endpoint or a writer. */
public final class SyntheticReadProvider extends ContentProvider {
    static final String AUTH="org.glukopapa.v4.lite.g0.core.synthetic";
    private G0Store store;
    private G0ReadGateway gateway;
    @Override public boolean onCreate() {
        store=new G0Store(getContext());
        gateway=new G0ReadGateway(store,SystemClock::elapsedRealtime,30000,16);
        return true;
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort) {
        synchronized(RegistryState.class) {
            var path=uri.getPathSegments();
            boolean first=path.size()==1 && "changes".equals(path.get(0));
            boolean next=path.size()==2 && "next".equals(path.get(0));
            if(!AUTH.equals(uri.getAuthority()) || (!first && !next) || uri.getQuery()!=null ||
               projection!=null || selection!=null || args!=null || sort!=null)
                throw new IllegalArgumentException("Unknown synthetic request");
            PackageInfo p=ProbeProvider.authorize(getContext(),first?AccessPolicy.Port.READ_CHANGES:AccessPolicy.Port.READ_PAGE);
            if(!getContext().getDatabasePath(G0Store.DB).isFile())
                throw new IllegalStateException("Synthetic fixture absent");
            String installKey=p.firstInstallTime+":"+p.lastUpdateTime+":"+p.getLongVersionCode();
            var caller=new G0ReadGateway.Caller(Binder.getCallingUid(),
                new G0Store.Scope("synthetic-p1","synthetic-a"),RegistryState.generation(getContext()),true,installKey);
            G0ReadGateway.Page page;
            try { page=first?gateway.first(caller,0,0,200):gateway.next(caller,path.get(1)); }
            catch(G0Store.Unknown e) { throw new IllegalArgumentException("Stale synthetic cursor"); }
            var out=new MatrixCursor(new String[]{"revision","ordinal","id","version","payload"});
            for(var row:page.rows()) out.addRow(new Object[]{row.revision(),row.ordinal(),row.id(),row.version(),row.payload()});
            Bundle extras=new Bundle();
            extras.putString("profile","synthetic-p1");
            extras.putLong("epoch",page.stamp().epoch());
            extras.putLong("revision",page.stamp().revision());
            extras.putLong("afterRevision",page.afterRevision());
            extras.putBoolean("transferComplete",page.transferComplete());
            extras.putString("nextCursor",page.nextCursor());
            out.setExtras(extras);
            return out;
        }
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri,ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri,ContentValues values,String s,String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri,String s,String[] a) { throw new UnsupportedOperationException(); }
}
