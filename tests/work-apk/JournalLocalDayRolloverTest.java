package org.glukopapa.v4.lite.m01;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;

public final class JournalLocalDayRolloverTest {
    private static void check(boolean condition,String reason) {
        if(!condition)throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        var yesterday=LocalDate.of(2026,12,8);
        var today=yesterday.plusDays(1);
        var archive=yesterday.minusDays(3);
        check(JournalLocalDay.onCalendarChange(yesterday,yesterday,today).equals(today),"Follow today at midnight");
        check(JournalLocalDay.onCalendarChange(archive,yesterday,today).equals(archive),"Keep an archived date");
        check(JournalLocalDay.onCalendarChange(today,today,yesterday).equals(yesterday),"Clamp a date after clock rollback");
        check(JournalLocalDay.onCalendarChange(archive,yesterday,today.plusDays(2)).equals(archive),"Keep archive after missed days");
        check(JournalLocalDay.onCalendarChange(yesterday,yesterday,today.plusDays(2)).equals(today.plusDays(2)),"Follow today after missed days");
        var berlin=ZoneId.of("Europe/Berlin");
        var spring=JournalLocalDay.window(LocalDate.of(2026,3,29),1,berlin);
        var autumn=JournalLocalDay.window(LocalDate.of(2026,10,25),1,berlin);
        check(Duration.between(spring.start(),spring.end()).toHours()==23,"Spring window is a local calendar day");
        check(Duration.between(autumn.start(),autumn.end()).toHours()==25,"Autumn window is a local calendar day");
        System.out.println("PASS 7 local-date rollover and archive checks");
    }
}
