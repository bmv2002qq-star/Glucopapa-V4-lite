package org.glukopapa.v4.lite.m01;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class JournalLocalDayTest {
    private static int count;
    private static void expect(Object expected,Object actual){
        if(!expected.equals(actual))throw new AssertionError("expected "+expected+", got "+actual);
        count++;
    }
    private static LocalDate date(String s){return LocalDate.parse(s);}
    private static Instant instant(String s){return Instant.parse(s);}
    public static void main(String[] args){
        var utc=ZoneId.of("UTC");var east=ZoneId.of("Pacific/Kiritimati");
        var west=ZoneId.of("Pacific/Honolulu");var europe=ZoneId.of("Europe/Berlin");
        var t=instant("2026-12-07T21:00:00Z");
        expect(date("2026-12-08"),JournalLocalDay.onZoneChange(date("2026-12-07"),utc,east,t));
        expect(date("2026-12-07"),JournalLocalDay.onZoneChange(date("2026-12-08"),east,west,t));
        expect(date("2026-12-05"),JournalLocalDay.onZoneChange(date("2026-12-05"),east,west,t));
        var spring=JournalLocalDay.window(date("2026-03-29"),1,europe);
        var fall=JournalLocalDay.window(date("2026-10-25"),1,europe);
        expect(23L,Duration.between(spring.start(),spring.end()).toHours());
        expect(25L,Duration.between(fall.start(),fall.end()).toHours());
        var period=JournalLocalDay.window(date("2026-12-08"),7,east);
        expect(date("2026-12-02"),period.first());
        expect(instant("2026-12-01T10:00:00Z"),period.start());
        expect(instant("2026-12-08T10:00:00Z"),period.end());
        var cutout=JournalLocalDay.window(date("2011-12-30"),1,ZoneId.of("Pacific/Apia"));
        expect(cutout.start(),cutout.end());
        System.out.println("PASS "+count+" journal-zone boundary checks");
    }
}
