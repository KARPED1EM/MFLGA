package com.mflga.detector;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

final class HistoryPeriods {
    enum Period { FUTURE, LAST_HOUR, TODAY, YESTERDAY, THIS_WEEK, THIS_MONTH, LAST_30_DAYS, EARLIER }

    private static final long HOUR = 3_600_000;
    private final long now;
    private final ZoneId zone;
    private final DateTimeFormatter format;
    private final LocalDate today;
    private final LocalDate monday;
    private long expires;

    HistoryPeriods(long now, ZoneId zone) {
        this.now = now;
        this.zone = zone;
        format = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss", Locale.ROOT).withZone(zone);
        today = date(now);
        monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        expires = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
    }

    private LocalDate date(long time) {
        return Instant.ofEpochMilli(time).atZone(zone).toLocalDate();
    }

    String timestamp(long time) {
        return format.format(Instant.ofEpochMilli(time));
    }

    Period period(long time) {
        if (time > now) {
            expires = Math.min(expires, time);
            return Period.FUTURE;
        }
        if (time > now - HOUR) {
            expires = Math.min(expires, time + HOUR);
            return Period.LAST_HOUR;
        }
        LocalDate day = date(time);
        if (day.equals(today)) return Period.TODAY;
        if (day.equals(today.minusDays(1))) return Period.YESTERDAY;
        if (!day.isBefore(monday)) return Period.THIS_WEEK;
        if (!day.isBefore(today.withDayOfMonth(1))) return Period.THIS_MONTH;
        if (!day.isBefore(today.minusDays(29))) return Period.LAST_30_DAYS;
        return Period.EARLIER;
    }

    boolean needsRefresh(long time, ZoneId currentZone) {
        return time < now || time >= expires || !currentZone.equals(zone);
    }
}
