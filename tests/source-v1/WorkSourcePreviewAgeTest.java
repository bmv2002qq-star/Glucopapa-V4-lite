package org.glukopapa.v4.lite.working;

import java.time.Duration;
import java.time.Instant;

final class WorkSourcePreviewAgeTest {
    private static final Instant NOW=Instant.parse("2000-01-01T00:00:00Z");
    private static final Duration MAX_AGE=Duration.ofMinutes(10);
    private static long ms(Instant measured) {
        return WorkSourcePreviewAge.remainingMillis(measured,NOW,MAX_AGE,20_000);
    }
    private static void eq(long expected,long actual) {
        if(expected!=actual)throw new AssertionError("Expected "+expected+" ms, got "+actual);
    }
    public static void main(String[] args) {
        var near=NOW.minusSeconds(599);
        eq(20_000,ms(NOW));
        eq(1_000,ms(near));
        eq(0,ms(NOW.minusSeconds(600)));
        eq(0,ms(NOW.minusSeconds(601)));
        eq(0,ms(NOW.plusNanos(1)));
        eq(0,ms(null));
        eq(0,ms(NOW.minusSeconds(600).plusNanos(1)));
        eq(650,WorkSourcePreviewAge.remainingAtHandoff(near,NOW.plusMillis(350),MAX_AGE,20_000,1_000,7000,7350));
        eq(650,WorkSourcePreviewAge.remainingAtHandoff(near,NOW.minusMillis(350),MAX_AGE,20_000,1_000,7000,7350));
        eq(0,WorkSourcePreviewAge.remainingAtHandoff(near,NOW.plusSeconds(1),MAX_AGE,20_000,1_000,7000,7001));
        eq(0,WorkSourcePreviewAge.remainingAtHandoff(near,NOW,MAX_AGE,20_000,1_000,7000,8000));
        eq(0,WorkSourcePreviewAge.remainingAtHandoff(near,NOW,MAX_AGE,20_000,1_000,7000,6999));
        System.out.println("PASS 12 xDrip technical visibility-budget cases");
    }
}
