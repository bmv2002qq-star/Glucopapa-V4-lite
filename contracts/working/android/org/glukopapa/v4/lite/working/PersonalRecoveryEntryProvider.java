package org.glukopapa.v4.lite.working;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import static org.glukopapa.v4.lite.working.PersonalRecoveryPeerContract.*;

/** Read-only product endpoint for the pinned CORE; neither queries personal data nor grants write access. */
public final class PersonalRecoveryEntryProvider extends ContentProvider {
    @Override public boolean onCreate(){return getContext()!=null && entry(getContext().getPackageName());}
    @Override public Bundle call(String method,String arg,Bundle input){
        if(!METHOD.equals(method) || arg!=null || input==null)return null;
        try{
            var host=getContext();var pm=host.getPackageManager();
            var caller=stamp(pm,CORE,EntryCorePin.SHA);
            var self=stamp(pm,host.getPackageName(),null);
            if(caller==null || self==null || !entry(self.pkg()) || caller.uid()==self.uid()
                || caller.uid()!=android.os.Binder.getCallingUid() || self.uid()!=android.os.Process.myUid())return null;
            var challenge=input.getString("challenge");
            return matches(input,caller,self,challenge) && current(host,caller) && current(host,self)
                ?request(caller,self,challenge):null;
        }catch(RuntimeException denied){return null;}
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
}
