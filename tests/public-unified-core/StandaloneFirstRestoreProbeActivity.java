package org.glukopapa.v4.lite.working;

/** Public CI fixture only; not on the ordinary CORE source roster. */
public final class StandaloneFirstRestoreProbeActivity extends WorkingV2FilesActivity {
    @Override protected boolean allowedPackage(){
        var intent=getIntent();
        return "org.glukopapa.v4.lite.core".equals(getPackageName())
            && intent!=null && intent.getData()==null && intent.getExtras()==null
            && intent.getAction()==null && intent.getClipData()==null;
    }
    @Override protected boolean firstRestoreOnly(){return true;}
    @Override protected boolean legacyImportAllowed(){return false;}
    @Override protected WorkingOwnerState firstRestoreOwner(){return new WorkingOwnerState(this);}
    @Override protected boolean activeOwner(){
        return allowedPackage() && recoveryRuntimeAllowed() && WorkLedgerMode.canStart(this)
            && firstRestoreOwner().firstRestoreAccessUnused();
    }
}
