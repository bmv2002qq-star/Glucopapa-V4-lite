package org.glukopapa.v4.lite.working;

/** Non-exported personal first-empty recovery. No QA mode or compatibility result grants a write. */
public final class PersonalRecoveryRestoreActivity extends WorkingV2FilesActivity {
    private volatile PersonalRecoveryPair pair;
    @Override protected void onCreate(android.os.Bundle state){
        super.onCreate(state);
        if(isFinishing())return;
        checkFirstRestoreReadiness(()->{
            var owner=firstRestoreOwner();
            if(owner.firstRestoreAccessUnused())pair=PersonalRecoveryPair.checked(this);
            return activeOwner()?"Восстановление только в новый пустой профиль.":firstRestoreBlockedMessage();
        });
    }
    @Override protected boolean allowedPackage(){
        return WorkBuildFeatures.PERSONAL_RECOVERY && WorkLedgerMode.FILES && WorkLedgerMode.functional()
            && WorkLedgerMode.canStart(this) && PersonalRecoveryPeerContract.CORE.equals(getPackageName());
    }
    @Override protected boolean recoveryRuntimeAllowed(){
        var i=getIntent();
        return i!=null && i.getData()==null && i.getClipData()==null && i.getAction()==null && i.getExtras()==null;
    }
    @Override protected boolean firstRestoreOnly(){return true;}
    @Override protected boolean legacyImportAllowed(){return false;}
    @Override protected WorkingOwnerState firstRestoreOwner(){return new WorkingOwnerState(this);}
    @Override protected boolean activeOwner(){
        var checked=pair;
        return allowedPackage() && checked!=null && firstRestoreOwner().firstRestoreAccessUnused()
            && checked.stillCurrent(this);
    }
    @Override protected String firstRestoreBlockedMessage(){
        if(!firstRestoreOwner().firstRestoreAccessUnused())return super.firstRestoreBlockedMessage();
        return "Для восстановления нужны совместимые модули еды и инъекций. Откройте экран заново после проверки комплекта.";
    }
}
