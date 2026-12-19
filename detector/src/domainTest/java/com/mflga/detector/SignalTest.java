package com.mflga.detector;

import com.mflga.detector.Signal.*;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public final class SignalTest {
    private static void check(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
    }

    public static void main(String[] args) {
        check(9, Signal.values().length);
        check(9L, Arrays.stream(Signal.values()).map(s -> s.identifier).distinct().count());
        check(4L, Arrays.stream(Signal.values()).filter(s -> s.group == Group.BINDER).count());
        check(Status.NOT_DETECTED, Signal.binder(false).status());
        check(Status.DETECTED, Signal.binder(true).status());
        check(Status.UNAVAILABLE, Reason.DENIED.status);
        check(Status.UNAVAILABLE, Reason.QUERY_FAILED.status);
        check(Status.NOT_DETECTED, Reason.PACKAGE_NOT_FOUND.status);
        check(Status.NOT_DETECTED, Signal.timestamp(null).status());
        check(Status.NOT_DETECTED, Signal.timestamp("0").status());
        check(Status.DETECTED, Signal.timestamp("1750000000000").status());
        check(Status.UNAVAILABLE, Signal.timestamp("-1").status());
        check(Status.UNAVAILABLE, Signal.timestamp("bad").status());
        check(Status.UNAVAILABLE, Signal.timestamp("9999999999999999999").status());
        var samples = new MockWindow();
        check(Status.UNAVAILABLE, samples.current(0).status());
        samples.add(20_001, true, 20_000);
        samples.add(5_000, true, 20_000);
        check(Status.UNAVAILABLE, samples.current(20_000).status());
        samples.add(20_000, true, 20_000);
        samples.add(19_999, false, 20_000);
        samples.add(20_000, false, 20_000);
        samples.add(21_000, false, 21_000);
        samples.add(19_999, true, 21_000);
        check(Status.DETECTED, samples.current(21_000).status());
        check(Status.DETECTED, samples.current(34_999).status());
        check(Status.NOT_DETECTED, samples.current(35_000).status());
        check(Status.UNAVAILABLE, samples.current(36_000).status());
        var yes = new Reading(Signal.FL, new Result(Reason.INSTALLED, "1.0"));
        var no = new Reading(Signal.ML, Signal.binder(false));
        var unknown = new Reading(Signal.MOCK, samples.current(36_000));
        for (Reading next : List.of(yes, no, unknown)) {
            check(false, next.result().changedDetectionFrom(null));
            check(false, next.result().changedDetectionFrom(next.result()));
        }
        check(false, no.result().changedDetectionFrom(unknown.result()));
        check(false, unknown.result().changedDetectionFrom(no.result()));
        check(false, new Result(Reason.INSTALLED, "2.0").changedDetectionFrom(yes.result()));
        for (Reading other : List.of(no, unknown)) {
            check(true, yes.result().changedDetectionFrom(other.result()));
            check(true, other.result().changedDetectionFrom(yes.result()));
        }
        var generic = new Reading(Signal.MOCK, new Result(Reason.MOCK_MARKED));
        check(Summary.NOT_DETECTED, Signal.fakeLocation(List.of(no, generic)));
        check(Summary.DETECTED, Signal.fakeLocation(List.of(yes, unknown)));
        check(Summary.EMPTY, Counts.of(List.of()).summary());
        check(Summary.UNAVAILABLE, Counts.of(List.of(unknown)).summary());
        check(Summary.NOT_DETECTED, Counts.of(List.of(no)).summary());
        check(Summary.INCONCLUSIVE, Counts.of(List.of(no, unknown)).summary());
        check(Summary.DETECTED, Counts.of(List.of(yes, no, unknown)).summary());
        check(new Counts(1, 1, 1), Counts.of(List.of(yes, no, unknown)));
    }
}
