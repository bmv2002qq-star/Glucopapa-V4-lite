package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Process;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.glukopapa.v4.lite.security.AccessPolicy.Decision;

/** Resolve the real caller on the Binder thread, before clearing identity or dispatching to a worker.
 * The registry must be private CORE-controlled state. No provider is exported by this class.
 */
final class AndroidWorkingCaller {
    private AndroidWorkingCaller() {}
    static Decision check(Context context, WorkingIpcGate.RegistryStore registry,
                          WorkingIpcGate.PortOfCall operation, String profile, int api) {
        int capturedUid = Binder.getCallingUid();
        return WorkingIpcGate.check(capturedUid, Process.myUid(), uid -> observe(context.getPackageManager(), uid),
            registry, operation, profile, api);
    }

    /** Must run on the original Android Binder thread, before dispatch or clearCallingIdentity. */
    static DeferredFactAuthorization captureForFactReview(Context context, WorkingIpcGate.RegistryStore registry,
            DeferredFactAuthorization.OwnerState owner, WorkingFactIntake.Operation operation,String profile,int api) {
        final int uid=Binder.getCallingUid();
        final PackageManager pm=context.getPackageManager();
        return DeferredFactAuthorization.capture(uid,Process.myUid(),operation,profile,api,u->observe(pm,u),registry,owner);
    }

    private static WorkingIpcGate.Peer observe(PackageManager pm, int uid) {
        try {
            String[] names = pm.getPackagesForUid(uid);
            if (names == null || names.length != 1 || names[0] == null) return null;
            var info = pm.getPackageInfo(names[0],PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
            if (!names[0].equals(info.packageName) || info.applicationInfo == null ||
                !info.applicationInfo.enabled || info.applicationInfo.uid != uid || info.signingInfo == null) return null;
            var signers = info.signingInfo.getApkContentsSigners();
            if (signers == null || signers.length != 1) return null;
            var fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray()));
            String[] after = pm.getPackagesForUid(uid);
            if (after == null || after.length != 1 || !info.packageName.equals(after[0])) return null;
            return new WorkingIpcGate.Peer(uid,info.packageName,fingerprint);
        } catch (PackageManager.NameNotFoundException | SecurityException | java.security.NoSuchAlgorithmException e) {
            return null;
        }
    }
}
