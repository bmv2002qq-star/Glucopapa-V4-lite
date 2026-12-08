package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import java.util.Set;

/** Explicit, no-result handoff from the pinned Journal to the owner-only CORE detail screen. */
public final class WorkJournalLinkActivity extends Activity {
    static final String ACTION="org.glukopapa.v4.lite.core.OPEN_EXACT_JOURNAL";
    private static final String M01=WorkingOwnerState.M01;
    private static final ComponentName CALLER=new ComponentName(M01,"org.glukopapa.v4.lite.m01.WorkingJournalActivity");
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        try {
            int uid=getLaunchedFromUid();
            if(state!=null || uid<android.os.Process.FIRST_APPLICATION_UID || uid==android.os.Process.myUid()
                || !CALLER.equals(getCallingActivity()) || !M01.equals(getCallingPackage()) || !M01.equals(getLaunchedFromPackage()))
                return;
            var in=getIntent();
            if(in==null || !ACTION.equals(in.getAction()) || !getComponentName().equals(in.getComponent())
                || in.getData()!=null || in.getClipData()!=null
                || (in.getFlags()&(Intent.FLAG_ACTIVITY_FORWARD_RESULT|Intent.FLAG_GRANT_READ_URI_PERMISSION
                    |Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    |Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))!=0)
                return;
            var extras=in.getExtras();
            if(extras==null || !extras.keySet().equals(Set.of(WorkingJournalLinkGrant.FACT)))return;
            String id=extras.getString(WorkingJournalLinkGrant.FACT);
            if(!WorkingJournalLinkGrant.factId(id))return;
            var owner=new WorkingOwnerState(this);
            var stamp=WorkInstalledModule.currentStamp(this,M01);
            if(stamp==null)return;
            var request=new WorkingJournalLinkGrant.Exact(id,uid,owner.grant(),stamp.lastUpdateTime());
            if(!WorkingJournalLinkGrant.stillAllowed(this,owner,request))return;
            startActivity(new Intent(this,WorkJournalDetailsActivity.class).setAction(WorkingJournalLinkGrant.ACTION)
                .putExtra(WorkingJournalLinkGrant.FACT,id).putExtra(WorkingJournalLinkGrant.UID,uid)
                .putExtra(WorkingJournalLinkGrant.GRANT,request.grant())
                .putExtra(WorkingJournalLinkGrant.UPDATED,request.updated()));
        }catch(RuntimeException denied){/* Invalid input or package change never exposes anything. */}
        finally{finish();}
    }
}
