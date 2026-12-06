package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.net.Uri;
import android.os.Bundle;

public final class JournalBinderInstrument extends Instrumentation {
    private static final Uri URI=Uri.parse("content://org.glukopapa.v4.lite.core.portprobe.journal");
    private boolean deny;
    @Override public void onCreate(Bundle args) { super.onCreate(args); deny="denied".equals(args.getString("case")); start(); }
    private Bundle call(String method,String profile,String cursor) {
        var request=new Bundle();
        request.putInt("api",1);
        request.putString("profile",profile);
        request.putString("from","2026-01-01T00:00:00Z");
        request.putString("to","2026-01-01T00:00:02Z");
        request.putInt("limit",1);
        if(cursor!=null) request.putString("cursor",cursor);
        return getTargetContext().getContentResolver().call(URI,method,null,request);
    }
    private static void check(boolean ok,String label){ if(!ok) throw new AssertionError(label); }
    private static void denied(Bundle b){ check(b!=null && "DENIED".equals(b.getString("code")) && b.size()==1,"No unauthorized data"); }
    private static String id(Bundle b) {
        check(b!=null && "OK".equals(b.getString("code")),"Expected journal page");
        String[] ids=b.getStringArray("ids"), times=b.getStringArray("occurred"), kinds=b.getStringArray("kind");
        check(ids!=null && times!=null && kinds!=null && ids.length==1 && times.length==1 && kinds.length==1 &&
            "MEAL".equals(kinds[0]),"Expected one fact summary");
        return ids[0];
    }
    @Override public void onStart() {
        var out=new Bundle();
        try {
            if(deny) denied(call("readPage.v1","probe",null));
            else {
                denied(call("readPage.v1","foreign",null));
                denied(call("write.v1","probe",null));
                var first=call("readPage.v1","probe",null);
                String a=id(first), token=first.getString("next");
                check(token!=null,"Expected cursor");
                var second=call("readPage.v1","probe",token);
                check(!a.equals(id(second)) && second.getString("next")==null,"Distinct second page");
                var stale=call("readPage.v1","probe",token);
                check("RESTART".equals(stale.getString("code")) && stale.size()==1,"No replay");
            }
            out.putString("detail",deny?"same package wrong signer denied":"actual separate signed M01; two pages; foreign profile and writes denied; no cursor replay");
            out.putString("result","PASS");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError e){
            out.putString("reason",e.toString()); out.putString("result","FAIL"); finish(Activity.RESULT_CANCELED,out);
        }
    }
}
