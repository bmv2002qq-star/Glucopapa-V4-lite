package org.glukopapa.v4.lite.g0.core;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import org.glukopapa.v4.lite.contract.Probe;

public final class ProbeProvider extends ContentProvider {
    private MarkerDb db;
    @Override public boolean onCreate() {
        db = new MarkerDb(getContext());
        return true;
    }
    private void verify() {
        int uid = Binder.getCallingUid();
        PackageManager pm = getContext().getPackageManager();
        String[] packages = pm.getPackagesForUid(uid);
        if (packages == null || packages.length != 1 || !Probe.M01.equals(packages[0])
                || pm.checkSignatures(Probe.CORE, Probe.M01) != PackageManager.SIGNATURE_MATCH
                || !getContext().getSharedPreferences("registry", 0).getBoolean("m01Enabled", true)) {
            throw new SecurityException("Module not authorized or disabled");
        }
        try {
            android.content.pm.ApplicationInfo info = pm.getApplicationInfo(Probe.M01, PackageManager.GET_META_DATA);
            android.os.Bundle meta = info.metaData;
            if (meta == null || !Probe.compatible(meta.getInt(Probe.META_MIN, -1), meta.getInt(Probe.META_MAX, -1)))
                throw new SecurityException("Incompatible module API");
        } catch (PackageManager.NameNotFoundException e) {
            throw new SecurityException("Module absent", e);
        }
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        verify();
        if (!Probe.URI.equals(uri.toString()) || projection != null || selection != null || args != null || sort != null) {
            throw new IllegalArgumentException("Unknown probe request");
        }
        MatrixCursor cursor = new MatrixCursor(new String[]{"marker","api"});
        cursor.addRow(new Object[]{db.marker(), Probe.API});
        return cursor;
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
}
