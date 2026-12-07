package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.net.Uri;
import android.os.Bundle;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

public final class FlowJournalInstrument extends Instrumentation {
    private int expected;
    @Override public void onCreate(Bundle args) { super.onCreate(args);expected=Integer.parseInt(args.getString("expected"));start(); }
    @Override public void onStart() {
        var report=new Bundle();
        try {
            var p=new Bundle();
            p.putString("profile","probe");p.putInt("api",1);p.putInt("limit",8);
            p.putString("from",Instant.now().minusSeconds(900).toString());
            p.putString("to",Instant.now().plusSeconds(5).toString());
            var r=getTargetContext().getContentResolver().call(Uri.parse("content://org.glukopapa.v4.lite.core.factstageprobe.journal"),
                "readPage.v1",null,p);
            if(r==null || !"OK".equals(r.getString("code")) || r.getString("next")!=null) throw new AssertionError("No valid journal");
            String[] data=r.getStringArray("kind"), ids=r.getStringArray("ids");
            var want=switch(expected) {
                case 0 -> List.<String>of();case 1 -> List.of("MEAL");case 2 -> List.of("INJECTION","MEAL");
                default -> throw new AssertionError("Invalid expectation");
            };
            if(data==null || ids==null || ids.length!=expected || new HashSet<>(Arrays.asList(ids)).size()!=expected ||
                !Arrays.stream(data).sorted().toList().equals(want)) throw new AssertionError("Unexpected facts/count");
            report.putString("detail","journal-expected-count-"+expected);
            report.putString("result","PASS");finish(Activity.RESULT_OK,report);
        } catch(Exception|AssertionError e) {
            report.putString("result","FAIL");report.putString("reason",android.util.Log.getStackTraceString(e));finish(Activity.RESULT_CANCELED,report);
        }
    }
}
