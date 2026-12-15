package org.glukopapa.v4.lite.working;

import java.time.Duration;
import java.time.Instant;

/** A short-lived native review may not record an obsolete or discontinuous device time. */
final class LocalMealConfirmationClock {
    private static final long MAX_REVIEW_MS=120_000;
    private static final Duration MAX_WALL_DRIFT=Duration.ofSeconds(5);
    private LocalMealConfirmationClock(){}
    static Instant checked(Instant openedWall,long openedElapsed,Instant currentWall,long currentElapsed){
        if(openedWall==null || currentWall==null || openedElapsed<0 || currentElapsed<openedElapsed)
            throw new IllegalArgumentException("Invalid confirmation clock");
        long age=currentElapsed-openedElapsed;
        if(age>=MAX_REVIEW_MS || currentWall.isBefore(openedWall)
            || Duration.between(openedWall.plusMillis(age),currentWall).abs().compareTo(MAX_WALL_DRIFT)>0)
            throw new IllegalArgumentException("Expired or changed confirmation clock");
        return currentWall;
    }
}
