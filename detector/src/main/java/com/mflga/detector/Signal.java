package com.mflga.detector;

import java.util.Collection;

import static com.mflga.detector.Signal.Status.*;

enum Signal {
    FL(Group.APP, "com.lerist.fakelocation"),
    XPOSED(Group.APP, "com.lerist.fakelocation.common.xposed"),
    ML(Group.BINDER, "service_fl_ml"),
    MW(Group.BINDER, "service_fl_mw"),
    NA(Group.BINDER, "service_fl_na"),
    XP(Group.BINDER, "service_fl_xp"),
    XPOSED_STATUS(Group.SYSTEM, "fl.xposed.status"),
    DIRECTORY(Group.SYSTEM, "/data/fl"),
    MOCK(Group.LOCATION, "Location.isMock()");

    enum Group { APP, BINDER, SYSTEM, LOCATION }
    enum Status { DETECTED, NOT_DETECTED, UNAVAILABLE }
    enum Summary { EMPTY, DETECTED, NOT_DETECTED, INCONCLUSIVE, UNAVAILABLE }

    enum Reason {
        INSTALLED(DETECTED), PACKAGE_NOT_FOUND(NOT_DETECTED),
        HANDLE(DETECTED), NO_HANDLE(NOT_DETECTED),
        TIMESTAMP(DETECTED), NO_TIMESTAMP(NOT_DETECTED), INVALID_TIMESTAMP(UNAVAILABLE),
        DIRECTORY_VISIBLE(DETECTED), PATH_VISIBLE(DETECTED), PATH_MISSING(NOT_DETECTED),
        MOCK_MARKED(DETECTED), MOCK_UNMARKED(NOT_DETECTED), NO_FIX(UNAVAILABLE), NO_PROVIDER(UNAVAILABLE),
        DENIED(UNAVAILABLE), QUERY_FAILED(UNAVAILABLE);

        final Status status;

        Reason(Status status) {
            this.status = status;
        }
    }

    record Result(Reason reason, String detail) {
        Result(Reason reason) { this(reason, ""); }
        Status status() { return reason.status; }

        boolean changedDetectionFrom(Result before) {
            return before != null && (before.status() == DETECTED) != (status() == DETECTED);
        }
    }

    record Reading(Signal signal, Result result) {}

    record Counts(int detected, int absent, int unavailable) {
        static Counts of(Collection<Reading> readings) {
            int yes = 0, no = 0, unknown = 0;
            for (Reading reading : readings) {
                switch (reading.result.status()) {
                    case DETECTED -> yes++;
                    case NOT_DETECTED -> no++;
                    case UNAVAILABLE -> unknown++;
                }
            }
            return new Counts(yes, no, unknown);
        }

        Summary summary() {
            if (detected > 0) return Summary.DETECTED;
            if (unavailable > 0) return absent > 0 ? Summary.INCONCLUSIVE : Summary.UNAVAILABLE;
            return absent > 0 ? Summary.NOT_DETECTED : Summary.EMPTY;
        }
    }

    static Summary fakeLocation(Collection<Reading> readings) {
        return Counts.of(readings.stream().filter(item -> item.signal != MOCK).toList()).summary();
    }

    final Group group;
    final String identifier;

    Signal(Group group, String identifier) {
        this.group = group;
        this.identifier = identifier;
    }

    static Result binder(boolean visible) {
        return new Result(visible ? Reason.HANDLE : Reason.NO_HANDLE);
    }

    static Result timestamp(String raw) {
        if (raw == null || raw.equals("0")) return new Result(Reason.NO_TIMESTAMP);
        try {
            if (Long.parseLong(raw) > 0) return new Result(Reason.TIMESTAMP, raw);
        } catch (NumberFormatException ignored) {
            // A third-party setting may contain non-numeric data.
        }
        return new Result(Reason.INVALID_TIMESTAMP, raw);
    }

    static final class MockWindow {
        private static final long MAX_AGE_MS = 15_000;
        private long lastSample = -MAX_AGE_MS;
        private long lastMarked = -MAX_AGE_MS;

        void add(long sampleTime, boolean marked, long now) {
            if (sampleTime < 0 || sampleTime > now || now - sampleTime >= MAX_AGE_MS) return;
            lastSample = Math.max(lastSample, sampleTime);
            if (marked) lastMarked = Math.max(lastMarked, sampleTime);
        }

        Result current(long now) {
            if (now - lastSample >= MAX_AGE_MS) return new Result(Reason.NO_FIX);
            return new Result(now - lastMarked < MAX_AGE_MS ? Reason.MOCK_MARKED : Reason.MOCK_UNMARKED);
        }
    }
}
