package org.glukopapa.v4.lite.working;

import java.time.Duration;
import java.time.Instant;

/** Visibility budget only; a recent xDrip display value is still not a verified reading. */
final class WorkSourcePreviewAge {
    private WorkSourcePreviewAge() {}

    static long remainingMillis(Instant measuredAt,Instant now,Duration maxAge,long maxUiMillis) {
        if(measuredAt==null || now==null || now.isBefore(measuredAt)
                || maxAge==null || maxAge.isZero() || maxAge.isNegative() || maxUiMillis<=0)return 0;
        var age=Duration.between(measuredAt,now);
        if(age.compareTo(maxAge)>=0)return 0;
        var remaining=maxAge.minus(age);
        // Round down and cap first, including when a duration cannot be represented in milliseconds.
        return remaining.compareTo(Duration.ofMillis(maxUiMillis))>=0?maxUiMillis:remaining.toMillis();
    }

    static long remainingAtHandoff(Instant measuredAt,Instant now,Duration maxAge,long maxUiMillis,
                                    long initialBudget,long observedElapsed,long renderedElapsed) {
        if(initialBudget<=0 || observedElapsed<0 || renderedElapsed<observedElapsed)return 0;
        long elapsed=renderedElapsed-observedElapsed;
        if(elapsed>=initialBudget)return 0;
        return Math.min(initialBudget-elapsed,remainingMillis(measuredAt,now,maxAge,maxUiMillis));
    }
}
