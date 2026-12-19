package com.mflga.detector;

import static com.mflga.detector.HistoryPeriods.Period.*;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

public final class HistoryPeriodsTest {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private static long at(String instant) {
        return Instant.parse(instant).toEpochMilli();
    }

    private static void check(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    public static void main(String[] args) {
        long now = at("2026-04-02T00:15:00+08:00");
        var periods = new HistoryPeriods(now, SHANGHAI);
        check(FUTURE, periods.period(now + 1));
        check(LAST_HOUR, periods.period(now));
        check(LAST_HOUR, periods.period(now - 3_599_999));
        check(YESTERDAY, periods.period(now - 3_600_000));
        check(THIS_WEEK, periods.period(at("2026-03-30T00:00:00+08:00")));
        check(LAST_30_DAYS, periods.period(at("2026-03-29T23:59:59+08:00")));
        check(LAST_30_DAYS, periods.period(at("2026-03-04T00:00:00+08:00")));
        check(EARLIER, periods.period(at("2026-03-03T23:59:59+08:00")));
        check(true, periods.needsRefresh(now + 1, SHANGHAI));

        periods = new HistoryPeriods(at("2026-01-31T12:00:00+08:00"), SHANGHAI);
        check(TODAY, periods.period(at("2026-01-31T11:00:00+08:00")));
        check(THIS_MONTH, periods.period(at("2026-01-01T00:00:00+08:00")));
        check(true, periods.needsRefresh(at("2026-02-01T00:00:00+08:00"), SHANGHAI));

        periods = new HistoryPeriods(now, SHANGHAI);
        check("2026-04-02  00:15:00", periods.timestamp(now));
        check(LAST_HOUR, periods.period(now - 3_599_000));
        check(false, periods.needsRefresh(now + 999, SHANGHAI));
        check(true, periods.needsRefresh(now + 1_000, SHANGHAI));
        check(true, periods.needsRefresh(now - 1, SHANGHAI));
        check(true, periods.needsRefresh(now, ZoneId.of("UTC")));
        check(TODAY, new HistoryPeriods(now, ZoneId.of("UTC")).period(now - 3_600_000));

        var newYork = ZoneId.of("America/New_York");
        periods = new HistoryPeriods(at("2026-03-08T03:10:00-04:00"), newYork);
        check(LAST_HOUR, periods.period(at("2026-03-08T01:20:00-05:00")));
        periods = new HistoryPeriods(at("2026-11-01T01:10:00-05:00"), newYork);
        check(TODAY, periods.period(at("2026-11-01T01:10:00-04:00")));
    }
}
