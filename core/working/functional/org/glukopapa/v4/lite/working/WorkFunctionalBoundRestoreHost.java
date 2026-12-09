package org.glukopapa.v4.lite.working;

/** Included only with the separately marked, emulator-only functional restore proof. */
public final class WorkFunctionalBoundRestoreHost extends WorkingV2FilesActivity {
    @Override protected boolean allowedPackage(){
        return WorkLedgerMode.functional()&&WorkLedgerMode.FILES&&WorkBuildFeatures.BOUND_ATTEMPTS
            &&WorkLedgerMode.canStart(this)&&"org.glukopapa.v4.lite.core".equals(getPackageName());
    }
    @Override protected boolean activeOwner(){
        if(!allowedPackage())return false;
        var owner=new WorkingOwnerState(this);
        return firstRestoreOnly()?owner.firstRestoreAccessUnused():owner.ready();
    }
    @Override protected boolean firstRestoreOnly(){return WorkBuildFeatures.FIRST_RESTORE;}
    @Override protected WorkingOwnerState firstRestoreOwner(){return new WorkingOwnerState(this);}
    @Override protected boolean legacyImportAllowed(){return false;}
}
