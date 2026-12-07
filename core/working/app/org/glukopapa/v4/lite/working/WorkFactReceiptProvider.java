package org.glukopapa.v4.lite.working;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** Authenticated same-role read only. No fact content and no listing. */
public final class WorkFactReceiptProvider extends ContentProvider {
    @Override public boolean onCreate() {
        return getContext()!=null && "org.glukopapa.v4.lite.core".equals(getContext().getPackageName())
            && WorkLedgerMode.canStart(getContext());
    }
    @Override public Bundle call(String method,String arg,Bundle input) {
        var reply=new Bundle();
        if(!"lookup.v1".equals(method) || arg!=null || input==null) {
            reply.putString("code","DENIED");return reply;
        }
        try {
            String profile=input.getString("profile"), request=input.getString("request");
            if(profile==null || profile.length()>128 || request==null ||
                !request.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")) {
                reply.putString("code","INVALID");return reply;
            }
            var r=WorkFactStageProvider.lookupFromBinder(profile,input.getInt("api",0),request);
            reply.putString("code",r.code().name());
            if(r.code()==WorkingFactIntake.Code.OK) {
                reply.putString("id",r.id());reply.putLong("revision",r.revision());reply.putString("digest",r.digest());
            }
        } catch(android.os.BadParcelableException e) { reply.putString("code","INVALID"); }
        return reply;
    }
    private static UnsupportedOperationException unsupported() { return new UnsupportedOperationException("Unsupported"); }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String sort) { throw unsupported(); }
    @Override public Uri insert(Uri u,ContentValues values) { throw unsupported(); }
    @Override public int delete(Uri u,String s,String[] a) { throw unsupported(); }
    @Override public int update(Uri u,ContentValues values,String s,String[] a) { throw unsupported(); }
    @Override public String getType(Uri u) { return null; }
}
