package com.mflga.detector;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.mflga.detector.Signal.Reason;
import com.mflga.detector.Signal.Result;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

final class Timeline extends SQLiteOpenHelper {
    private record Change(Signal signal, Result before, Result after, long time, long generation) {}
    record Snapshot(long session, List<Signal.Reading> readings) {}
    record Event(long id, long time, Signal signal, Result before, Result after) {}

    static final AtomicLong readingsRevision = new AtomicLong();
    static final AtomicLong eventsRevision = new AtomicLong();
    static final AtomicLong clears = new AtomicLong();
    private static final Object historyLock = new Object();
    private static long lastSession;

    private final EnumMap<Signal, Result> observed = new EnumMap<>(Signal.class);
    private final EnumMap<Signal, Result> pending = new EnumMap<>(Signal.class);
    private final List<Change> changes = new ArrayList<>();
    private long session;

    Timeline(Context context) {
        super(context, "timeline.db", null, 1);
        setWriteAheadLoggingEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE snapshot (signal TEXT PRIMARY KEY, session INTEGER NOT NULL,"
                + " reason TEXT NOT NULL, detail TEXT NOT NULL)");
        db.execSQL("CREATE TABLE events (_id INTEGER PRIMARY KEY, time_ms INTEGER NOT NULL,"
                + " signal TEXT NOT NULL, previous_reason TEXT NOT NULL, previous_detail TEXT NOT NULL,"
                + " reason TEXT NOT NULL, detail TEXT NOT NULL)");
        db.execSQL("CREATE INDEX events_time ON events(time_ms DESC, _id DESC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unexpected timeline version " + oldVersion);
    }

    long begin() {
        synchronized (historyLock) {
            try (var query = getReadableDatabase().compileStatement("SELECT COALESCE(MAX(session),0) FROM snapshot")) {
                lastSession = Math.max(lastSession, query.simpleQueryForLong()) + 1;
                session = lastSession;
                return session;
            }
        }
    }

    boolean observe(Signal signal, Result result) {
        long generation = clears.get();
        Result before = observed.put(signal, result);
        if (result.equals(before)) return false;
        pending.put(signal, result);
        if (result.changedDetectionFrom(before)) {
            changes.add(new Change(signal, before, result, System.currentTimeMillis(), generation));
        }
        return true;
    }

    void flush() {
        if (pending.isEmpty()) return;
        synchronized (historyLock) {
            if (session != lastSession) return;
            SQLiteDatabase db = getWritableDatabase();
            boolean added = false;
            db.beginTransaction();
            try {
                pending.forEach((signal, result) -> db.execSQL(
                        "INSERT INTO snapshot(signal,session,reason,detail) VALUES(?,?,?,?)"
                                + " ON CONFLICT(signal) DO UPDATE SET session=excluded.session,"
                                + " reason=excluded.reason,detail=excluded.detail",
                        new Object[]{signal.name(), session, result.reason().name(), result.detail()}));
                for (Change change : changes) {
                    if (change.generation != clears.get()) continue;
                    db.execSQL("INSERT INTO events(time_ms,signal,previous_reason,previous_detail,reason,detail)"
                                    + " VALUES(?,?,?,?,?,?)", new Object[]{change.time,
                                    change.signal.name(), change.before.reason().name(), change.before.detail(),
                                    change.after.reason().name(), change.after.detail()});
                    added = true;
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            pending.clear();
            changes.clear();
            readingsRevision.incrementAndGet();
            if (added) eventsRevision.incrementAndGet();
        }
    }

    void clearHistory() {
        synchronized (historyLock) {
            getWritableDatabase().delete("events", null, null);
            clears.incrementAndGet();
            eventsRevision.incrementAndGet();
        }
    }

    Snapshot snapshot() {
        var items = new EnumMap<Signal, Result>(Signal.class);
        long id = 0;
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT signal,reason,detail,session FROM snapshot"
                + " WHERE session=(SELECT MAX(session) FROM snapshot)", null)) {
            while (rows.moveToNext()) {
                id = rows.getLong(3);
                items.put(Signal.valueOf(rows.getString(0)), new Result(Reason.valueOf(rows.getString(1)), rows.getString(2)));
            }
        }
        var readings = new ArrayList<Signal.Reading>();
        items.forEach((signal, result) -> readings.add(new Signal.Reading(signal, result)));
        return new Snapshot(id, readings);
    }

    private static final int PAGE_SIZE = 30;
    record PageKey(long time, long id, long maxId) {}
    record Page(List<Event> events, PageKey next) {}

    Page events(PageKey after) {
        // Pin the feed to the first page, including when delayed events arrive out of order.
        String query = "SELECT _id,time_ms,signal,previous_reason,previous_detail,reason,detail"
                + (after == null ? ",(SELECT MAX(_id) FROM events)" : "")
                + " FROM events"
                + (after == null ? "" : " WHERE (time_ms,_id)<(?,?) AND _id<=?")
                + " ORDER BY time_ms DESC,_id DESC LIMIT " + (PAGE_SIZE + 1);
        String[] args = after == null ? null : new String[]{Long.toString(after.time),
                Long.toString(after.id), Long.toString(after.maxId)};
        var page = new ArrayList<Event>(PAGE_SIZE);
        try (Cursor rows = getReadableDatabase().rawQuery(query, args)) {
            while (rows.moveToNext()) {
                if (page.size() == PAGE_SIZE) {
                    Event last = page.get(PAGE_SIZE - 1);
                    long maxId = after == null ? rows.getLong(7) : after.maxId;
                    return new Page(page, new PageKey(last.time, last.id, maxId));
                }
                page.add(event(rows));
            }
        }
        return new Page(page, null);
    }

    private static Event event(Cursor cursor) {
        return new Event(cursor.getLong(0), cursor.getLong(1), Signal.valueOf(cursor.getString(2)),
                new Result(Reason.valueOf(cursor.getString(3)), cursor.getString(4)),
                new Result(Reason.valueOf(cursor.getString(5)), cursor.getString(6)));
    }
}
