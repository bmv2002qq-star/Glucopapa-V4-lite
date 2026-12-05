package org.glukopapa.v4.lite.g0.core;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import android.os.ParcelFileDescriptor;

public final class ArchiveGateRunner extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle args) { super.onCreate(args); this.args=args; start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        File staged=null;
        try {
            if("yes".equals(args.getString("sourceNoPin"))){
                var gate=new org.glukopapa.v4.lite.source.AndroidXdripPort(getTargetContext(),new android.os.CancellationSignal());
                try{
                    org.glukopapa.v4.lite.source.ProviderReadGate.read("synthetic-p1",null,gate,java.time.Instant.now(),
                        new org.glukopapa.v4.lite.cgm.CgmIntake(java.time.Duration.ZERO));
                    throw new IllegalStateException("Missing pin accepted");
                }catch(SecurityException expected){}
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("cgmDashboard"))){
                result.putString("detail",CgmDashboardProof.run(this,getTargetContext()));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("modelInput"))){
                result.putString("detail",ModelInputProof.run(getTargetContext()));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("settingsUi"))){
                result.putString("detail",SettingsUiProof.run(this,getTargetContext()));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String backup=args.getString("backup");
            if(backup!=null){
                result.putString("digest",FixtureBackupProof.run(getTargetContext(),backup));
                result.putInt("pid",android.os.Process.myPid());result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("backupCompat"))){
                result.putString("detail",BackupCompatibilityProof.run(getTargetContext()));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("epochUi"))){
                result.putString("detail",EpochUiProof.run(this,getTargetContext()));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if("yes".equals(args.getString("backupUi"))){
                result.putString("detail",BackupUiProof.run(this,getTargetContext()));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String restore=args.getString("restore");
            if(restore!=null){
                result.putString("digest",FixtureRestoreProof.run(getTargetContext(),restore));
                result.putInt("pid",android.os.Process.myPid());result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String settings=args.getString("settings");
            if(settings!=null){
                result.putString("digest",SettingsFixtureProof.run(getTargetContext(),settings));
                result.putInt("pid",android.os.Process.myPid());result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String inventory=args.getString("inventory");
            if(inventory!=null){
                var list=ModuleInventory.read(getTargetContext());
                String states=list.stream().map(e->e.spec().id()+":"+e.status()).collect(java.util.stream.Collectors.joining(","));
                if(!states.equals(inventory))throw new IllegalStateException("Inventory: "+states);
                result.putString("detail",states);result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String correction=args.getString("correction");
            if(correction!=null){
                result.putString("digest",CorrectionFixtureProof.run(getTargetContext(),correction));
                result.putInt("pid",android.os.Process.myPid());
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            String unified=args.getString("unified");
            if(unified!=null){
                result.putString("digest",UnifiedFixtureProof.run(getTargetContext(),unified));
                result.putInt("pid",android.os.Process.myPid());
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);return;
            }
            String cgm=args.getString("cgm");
            if(cgm!=null){
                result.putString("digest",CgmFixtureProof.run(getTargetContext(),cgm));
                result.putInt("pid",android.os.Process.myPid());
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);return;
            }
            String typedIpc=args.getString("typedIpc");
            if(typedIpc!=null){
                result.putString("detail",TypedIpcAdmin.run(getTargetContext(),typedIpc));
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);return;
            }
            String typed=args.getString("typed");
            if(typed!=null) {
                result.putString("digest",TypedFixtureProof.run(getTargetContext(),typed));
                result.putInt("pid",android.os.Process.myPid());
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);
                return;
            }
            String store=args.getString("store");
            if(store!=null) {
                result.putString("digest",StoreProof.run(getTargetContext(),store));
                result.putInt("pid",android.os.Process.myPid());
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);
                return;
            }
            String registry=args.getString("registry");
            if (registry != null) {
                if (!"enabled".equals(registry) && !"disabled".equals(registry))
                    throw new IllegalArgumentException("Invalid registry mode");
                RegistryState.setEnabled(getTargetContext(),"enabled".equals(registry));
                result.putString("registry", registry);
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);
                return;
            }
            staged=File.createTempFile("gate-", ".apk", getTargetContext().getCacheDir());
            try (ParcelFileDescriptor fd=getUiAutomation().executeShellCommand("cat /data/local/tmp/g0-candidate.apk");
                 InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd);
                 FileOutputStream out=new FileOutputStream(staged)) {
                byte[] buffer=new byte[32768]; int n; long total=0;
                while ((n=in.read(buffer))!=-1) {
                    total+=n; if(total>32L*1024*1024) throw new IllegalStateException("oversize fixture");
                    out.write(buffer,0,n);
                }
            }
            if(staged.length()==0) throw new IllegalStateException("empty fixture");
            String actual="ACCEPT";
            try {
                String pkg=args.getString("expectedPackage");
                if(pkg==null)ArchiveGate.verify(getTargetContext(),staged);
                else ArchiveGate.verify(getTargetContext(),staged,pkg);
            }
            catch(SecurityException e) { actual=e.getMessage(); }
            String expected=args.getString("expected");
            result.putString("actual",actual);
            if(!actual.equals(expected)) throw new IllegalStateException("Expected "+expected+"; got "+actual);
            result.putString("result","PASS");
            finish(Activity.RESULT_OK,result);
        } catch(Exception e) {
            result.putString("result","FAIL"); result.putString("error",e.toString());
            finish(Activity.RESULT_CANCELED,result);
        } finally { if(staged!=null) staged.delete(); }
    }
}
