package org.glukopapa.v4.lite.g0.core;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import org.glukopapa.v4.lite.security.AccessPolicy;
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
    private static String signer(PackageInfo p) {
        Signature[] signatures=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
        if(signatures==null || signatures.length!=1) throw new SecurityException("Module not authorized or disabled");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray()));
        } catch(java.security.NoSuchAlgorithmException e) { throw new SecurityException("Signer unavailable",e); }
    }
    private void verify() {
        int uid=Binder.getCallingUid();
        PackageManager pm=getContext().getPackageManager();
        String[] packages=pm.getPackagesForUid(uid);
        if(packages==null || packages.length!=1 || !Probe.M01.equals(packages[0]))
            throw new SecurityException("Module not authorized or disabled");
        try {
            int flags=PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA;
            PackageInfo installed=pm.getPackageInfo(Probe.M01,flags);
            PackageInfo own=pm.getPackageInfo(Probe.CORE,flags);
            if(installed.applicationInfo==null || installed.applicationInfo.uid!=uid ||
                    pm.checkSignatures(Probe.CORE,Probe.M01)!=PackageManager.SIGNATURE_MATCH)
                throw new SecurityException("Module not authorized or disabled");
            android.os.Bundle meta=installed.applicationInfo.metaData;
            int min=meta==null?-1:meta.getInt(Probe.META_MIN,-1);
            int max=meta==null?-1:meta.getInt(Probe.META_MAX,-1);
            boolean enabled=getContext().getSharedPreferences("registry",0).getBoolean("m01Enabled",true);
            // The only registered G0 client and scope are fixed by CORE, not request arguments.
            var domain=AccessPolicy.Domain.TEST;
            var port=AccessPolicy.Port.READ_SNAPSHOT;
            var identity=new AccessPolicy.Identity(uid,installed.packageName,signer(installed),domain);
            var registry=new AccessPolicy.Registry(AccessPolicy.Module.M01,Probe.M01,signer(own),domain,
                    min,max,enabled,"g0-synthetic",Set.of(port));
            var request=new AccessPolicy.Request(port,domain,"g0-synthetic",Probe.API);
            var decision=AccessPolicy.check(identity,registry,request);
            if(decision==AccessPolicy.Decision.INCOMPATIBLE_API) throw new SecurityException("Incompatible module API");
            if(decision!=AccessPolicy.Decision.ALLOW) throw new SecurityException("Module not authorized or disabled");
        } catch(PackageManager.NameNotFoundException e) {
            throw new SecurityException("Module absent",e);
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
