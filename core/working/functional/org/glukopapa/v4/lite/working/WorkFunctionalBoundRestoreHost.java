package org.glukopapa.v4.lite.working;

/** Included only with the separately marked, emulator-only functional restore proof. */
public final class WorkFunctionalBoundRestoreHost extends WorkingV2FilesActivity {
    @Override protected boolean allowedPackage(){
        return WorkLedgerMode.functional()&&WorkLedgerMode.FILES&&WorkBuildFeatures.BOUND_ATTEMPTS
            &&WorkLedgerMode.canStart(this)&&"org.glukopapa.v4.lite.core".equals(getPackageName());
    }
    @Override protected boolean activeOwner(){return allowedPackage()&&new WorkingOwnerState(this).ready();}
    @Override protected boolean legacyImportAllowed(){return false;}
}
