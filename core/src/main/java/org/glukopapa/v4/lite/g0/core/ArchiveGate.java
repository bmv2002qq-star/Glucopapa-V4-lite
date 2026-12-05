package org.glukopapa.v4.lite.g0.core;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Bundle;
import java.io.File;
import java.util.Arrays;
import org.glukopapa.v4.lite.contract.Probe;

final class ArchiveGate {
    private static final int FLAGS = PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_META_DATA;
    private ArchiveGate() {}
    private static Signature[] signers(PackageInfo p) {
        if (p.signingInfo == null) throw new SecurityException("No signing certificate");
        return p.signingInfo.getApkContentsSigners();
    }
    static PackageInfo verify(Context context, File apk) throws Exception {
        return verify(context,apk,Probe.M01);
    }
    static PackageInfo verify(Context context,File apk,String expectedPackage)throws Exception{
        if(ModuleInventory.SPECS.stream().noneMatch(s->s.pkg().equals(expectedPackage)))
            throw new SecurityException("Unexpected package");
        PackageManager pm=context.getPackageManager();
        PackageInfo candidate = pm.getPackageArchiveInfo(apk.getAbsolutePath(), FLAGS);
        if (candidate == null || !expectedPackage.equals(candidate.packageName)) {
            throw new SecurityException("Unexpected package");
        }
        PackageInfo core = pm.getPackageInfo(Probe.CORE, FLAGS);
        Signature[] actual = signers(candidate), trusted = signers(core);
        // G0 intentionally accepts only a single exact signer, not lineage or multi-signer APKs.
        if (actual.length != 1 || trusted.length != 1 || !Arrays.equals(actual, trusted)) {
            throw new SecurityException("Unexpected signer");
        }
        if (candidate.applicationInfo == null || candidate.applicationInfo.minSdkVersion > android.os.Build.VERSION.SDK_INT) {
            throw new SecurityException("Unsupported Android version");
        }
        Bundle meta = candidate.applicationInfo.metaData;
        if (meta == null || !Probe.compatible(meta.getInt(Probe.META_MIN, -1), meta.getInt(Probe.META_MAX, -1))) {
            throw new SecurityException("Incompatible API");
        }
        try {
            PackageInfo old = pm.getPackageInfo(expectedPackage, FLAGS);
            if (!Arrays.equals(signers(old), trusted) || candidate.getLongVersionCode() <= old.getLongVersionCode()) {
                throw new SecurityException("Not a trusted forward update");
            }
        } catch (PackageManager.NameNotFoundException absent) {
            // Initial installation is allowed.
        }
        return candidate;
    }
}
