package org.glukopapa.v4.lite.working;

import java.time.*;
import static org.glukopapa.v4.lite.working.FactLocalTime.State.*;

public final class FactLocalTimeTest {
    private static void assertChoice(FactLocalTime.State state,String wall,ZoneId before,ZoneId current,Instant now,String timestamp){
        var choice=FactLocalTime.select(LocalDateTime.parse(wall),before,current,now);
        var expected=timestamp==null?null:Instant.parse(timestamp);
        if(choice.state()!=state || !java.util.Objects.equals(choice.instant(),expected))throw new AssertionError(choice);
    }
    public static void main(String[] args){
        var paris=ZoneId.of("Europe/Paris");var utc=ZoneOffset.UTC;
        var now=Instant.parse("2026-12-07T11:00:00Z");
        assertChoice(ZONE_CHANGED,"2026-12-07T10:00",paris,utc,now,null);
        assertChoice(AMBIGUOUS,"2026-03-29T02:30",paris,paris,now,null);
        assertChoice(AMBIGUOUS,"2026-10-25T02:30",paris,paris,now,null);
        assertChoice(FUTURE,"2026-12-07T12:01",paris,paris,now,null);
        assertChoice(ACCEPTED,"2026-12-07T12:00",paris,paris,now,"2026-12-07T11:00:00Z");
        assertChoice(ACCEPTED,"2026-12-06T12:03",paris,paris,now,"2026-12-06T11:03:00Z");
        System.out.println("PASS six time cases: zone change, DST gap and overlap, future rejection and exact past conversion");
    }
}
