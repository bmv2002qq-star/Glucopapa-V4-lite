package org.glukopapa.v4.lite.working;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** Converts only the explicit wall time. No DST guess and no fallback to the old draft. */
final class FactLocalTime {
    enum State { ACCEPTED, ZONE_CHANGED, AMBIGUOUS, FUTURE }
    record Choice(State state,Instant instant) {}
    private FactLocalTime(){}
    static Choice select(LocalDateTime local,ZoneId opened,ZoneId current,Instant now) {
        if(!opened.equals(current))return new Choice(State.ZONE_CHANGED,null);
        var offsets=opened.getRules().getValidOffsets(local);
        if(offsets.size()!=1)return new Choice(State.AMBIGUOUS,null);
        var instant=local.toInstant(offsets.get(0));
        return instant.isAfter(now)?new Choice(State.FUTURE,null):new Choice(State.ACCEPTED,instant);
    }
}
