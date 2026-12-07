package org.glukopapa.v4.lite.working;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import java.time.Instant;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.Operation;

/** Only stages a bounded proposal. Never exposes confirmation, receipts, stored facts, or native view handles. */
public abstract class WorkingFactProposalProvider extends ContentProvider {
    abstract WorkingFactReviewInbox inbox();
    abstract WorkingIpcGate.RegistryStore registry();
    abstract DeferredFactAuthorization.OwnerState ownerState();

    @Override public final Bundle call(String method,String arg,Bundle extras) {
        if(arg!=null || extras==null || inbox()==null) return reply("DENIED");
        Operation operation;
        if("offerMeal.v1".equals(method)) operation=Operation.COMMIT_MEAL;
        else if("offerInjection.v1".equals(method)) operation=Operation.COMMIT_INJECTION;
        else return reply("DENIED");
        try {
            String profile=extras.getString("profile"), request=extras.getString("request"), time=extras.getString("occurred");
            if(profile==null || profile.length()>128 || request==null || request.length()>128 ||
               time==null || time.length()>35) return reply("INVALID");
            var bytes=extras.getByteArray("fact");
            if(bytes==null || bytes.length>131_072) return reply("INVALID");
            return reply(inbox().stageFromBinder(getContext(),registry(),ownerState(),operation,profile,
                extras.getInt("api",0),request,Instant.parse(time),bytes).name());
        } catch (android.os.BadParcelableException | java.time.DateTimeException | IllegalArgumentException e) {
            return reply("INVALID");
        }
    }
    private static Bundle reply(String result) { var b=new Bundle();b.putString("code",result);return b; }
    private static UnsupportedOperationException unsupported() { return new UnsupportedOperationException("Unsupported"); }
    @Override public final Cursor query(Uri u,String[] p,String s,String[] a,String sort) { throw unsupported(); }
    @Override public final Uri insert(Uri u,ContentValues values) { throw unsupported(); }
    @Override public final int delete(Uri u,String s,String[] a) { throw unsupported(); }
    @Override public final int update(Uri u,ContentValues values,String s,String[] a) { throw unsupported(); }
    @Override public final String getType(Uri u) { return null; }
}
