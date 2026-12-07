package org.glukopapa.v4.lite.m01;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

final class JournalLocalDay {
    private JournalLocalDay() {}
    record Window(LocalDate first, Instant start, Instant end) {}

    static LocalDate onZoneChange(LocalDate selected, ZoneId previous, ZoneId current, Instant now) {
        LocalDate today=now.atZone(current).toLocalDate();
        if(selected.equals(now.atZone(previous).toLocalDate()) || selected.isAfter(today))return today;
        return selected;
    }

    static Window window(LocalDate last,int days,ZoneId zone) {
        var first=last.minusDays(days-1L);
        return new Window(first,first.atStartOfDay(zone).toInstant(),
            last.plusDays(1).atStartOfDay(zone).toInstant());
    }
}
