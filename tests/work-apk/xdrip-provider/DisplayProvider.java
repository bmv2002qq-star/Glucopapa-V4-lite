package org.glukopapa.v4.lite.test.providersim;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

/** Synthetic one-row simulator on a disposable emulator. Never bundled or user-installable. */
public final class DisplayProvider extends ContentProvider {
    private static boolean disposable(){return Build.VERSION.SDK_INT==36 && "ranchu".equals(Build.HARDWARE);}
    @Override public boolean onCreate(){return disposable();}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] selectionArgs,String order){
        if(!disposable() || uri==null || !"/bg".equals(uri.getPath()) || !"bg".equals(selection)
            || projection!=null || selectionArgs!=null || order!=null)
            throw new SecurityException("Simulator only supports its expected read");
        Log.i("GP4_SIM_READ","one display read");
        var row=new MatrixCursor(new String[]{"timestamp","mgdl","delta_name","isstale","isreallystale"},1);
        row.addRow(new Object[]{System.currentTimeMillis()-1000L,123.5d,"Flat",0,0});
        return row;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
}
