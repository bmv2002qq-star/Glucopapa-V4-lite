package org.glukopapa.v4.lite.source;

import android.content.Context;
import android.os.CancellationSignal;
import android.os.Looper;
import java.time.Clock;
import java.time.Duration;
import org.glukopapa.v4.lite.cgm.CgmIntake;

/** Binds the CORE read-only source status to Android. Does not grant or store any pin. */
public final class AndroidDisplayStatus {
    private AndroidDisplayStatus() {}

    public static DisplaySourceStatus.Status check(Context context, CancellationSignal cancellation,
                                                   String profile, XdripDisplayContract.Pin approvedPin,
                                                   Clock clock, Duration maxAge, CgmIntake intake) {
        return check(context,cancellation,profile,approvedPin,"",clock,maxAge,intake);
    }
    public static DisplaySourceStatus.Status check(Context context,CancellationSignal cancellation,
                                                   String profile,XdripDisplayContract.Pin approvedPin,String apkSha256,
                                                   Clock clock,Duration maxAge,CgmIntake intake){
        if (Looper.getMainLooper() == Looper.myLooper()) {
            throw new IllegalStateException("CORE source check requires a worker thread");
        }
        cancellation.throwIfCanceled();
        var port = new AndroidXdripPort(context,cancellation,approvedPin,apkSha256);
        var result = DisplaySourceStatus.check(profile, approvedPin, port, clock, maxAge, intake);
        cancellation.throwIfCanceled();
        return result;
    }

    public static DisplaySourceStatus.Preview preview(Context context, CancellationSignal cancellation,
                                                      String profile, XdripDisplayContract.Pin approvedPin,
                                                      Clock clock, Duration maxAge, CgmIntake intake) {
        return preview(context,cancellation,profile,approvedPin,"",clock,maxAge,intake);
    }
    public static DisplaySourceStatus.Preview preview(Context context,CancellationSignal cancellation,
                                                      String profile,XdripDisplayContract.Pin approvedPin,String apkSha256,
                                                      Clock clock,Duration maxAge,CgmIntake intake){
        if (Looper.getMainLooper() == Looper.myLooper()) {
            throw new IllegalStateException("CORE source preview requires a worker thread");
        }
        cancellation.throwIfCanceled();
        var result = DisplaySourceStatus.preview(profile, approvedPin, new AndroidXdripPort(context,cancellation,approvedPin,apkSha256),
            clock, maxAge, intake);
        cancellation.throwIfCanceled();
        return result;
    }
}
