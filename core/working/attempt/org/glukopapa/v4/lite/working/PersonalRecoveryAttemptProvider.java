package org.glukopapa.v4.lite.working;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import static org.glukopapa.v4.lite.working.PersonalRecoveryPeerContract.*;

/** Opt-in ordinary recording port, with no TEST capabilities, sessions or fixture authority. */
public final class PersonalRecoveryAttemptProvider extends ContentProvider {
    private WorkBoundRecordingPort recording;
    @Override public boolean onCreate(){
        if(!allowed())return false;
        recording=new WorkBoundRecordingPort(getContext(),"gp4-personal-attempt-hmac-v1",this::capture);
        return true;
    }
    private boolean allowed(){
        var c=getContext();
        return c!=null && CORE.equals(c.getPackageName()) && WorkBuildFeatures.BOUND_ATTEMPTS
            && WorkLedgerMode.functional() && WorkLedgerMode.canStart(c);
    }
    private java.util.function.BooleanSupplier capture(int caller){
        var c=getContext();var pm=c.getPackageManager();
        var peers=pm.getPackagesForUid(caller);
        if(peers==null || peers.length!=1 || !entry(peers[0]))return null;
        var self=stamp(pm,CORE,null);
        var p=stamp(pm,peers[0],M02.equals(peers[0])?WorkPairPins.M02:WorkPairPins.M03);
        if(self==null || p==null || self.uid()!=android.os.Process.myUid() || p.uid()!=caller || p.uid()==self.uid())
            return null;
        return ()->allowed() && current(c,self) && current(c,p);
    }
    @Override public Bundle call(String method,String arg,Bundle input){
        // No capability/write state flows from any TEST receiver.
        if(recording!=null && allowed())return recording.call(method,arg,input);
        var r=new Bundle();r.putString("code","DENIED");return r;
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
}
