package org.glukopapa.v4.lite.working;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** call-only adapter; registered explicitly by the selected build. */
public abstract class WorkingJournalContentPort extends ContentProvider {
    abstract WorkingJournalPort journal();
    @Override public final Bundle call(String method, String arg, Bundle extras) {
        var result = new Bundle();
        if (!"readPage.v1".equals(method) || arg != null || extras == null) {
            result.putString("code","DENIED");
            return result;
        }
        var port=journal();
        if (port==null) { result.putString("code","DENIED"); return result; }
        WorkingJournalPort.Reply reply;
        try {
            reply = port.read(extras.getInt("api",0),extras.getString("profile"),
                extras.getString("from"),extras.getString("to"),extras.getInt("limit",0),extras.getString("cursor"));
        } catch (android.os.BadParcelableException | ClassCastException e) {
            result.putString("code","BAD_QUERY");
            return result;
        }
        result.putString("code",reply.code().name());
        if (reply.code() == WorkingJournalPort.Code.OK) {
            int n = reply.entries().size();
            String[] ids = new String[n], times = new String[n], kinds = new String[n];
            for (int i=0;i<n;i++) {
                var entry = reply.entries().get(i);
                ids[i]=entry.id(); times[i]=entry.occurred().toString(); kinds[i]=entry.kind();
            }
            result.putStringArray("ids",ids);
            result.putStringArray("occurred",times);
            result.putStringArray("kind",kinds);
            if (reply.next()!=null) result.putString("next",reply.next());
        }
        return result;
    }
    @Override public final Cursor query(Uri u, String[] p, String s, String[] a, String sort) { throw unsupported(); }
    @Override public final Uri insert(Uri u, ContentValues v) { throw unsupported(); }
    @Override public final int update(Uri u, ContentValues v, String s, String[] a) { throw unsupported(); }
    @Override public final int delete(Uri u, String s, String[] a) { throw unsupported(); }
    @Override public final String getType(Uri u) { return null; }
    private static UnsupportedOperationException unsupported() { return new UnsupportedOperationException("Unsupported"); }
}
