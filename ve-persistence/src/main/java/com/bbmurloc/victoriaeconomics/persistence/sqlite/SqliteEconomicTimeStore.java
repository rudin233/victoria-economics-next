package com.bbmurloc.victoriaeconomics.persistence.sqlite;

import com.bbmurloc.victoriaeconomics.time.EconomicCalendar;
import com.bbmurloc.victoriaeconomics.time.EconomicClockState;
import com.bbmurloc.victoriaeconomics.time.EconomicDuration;
import com.bbmurloc.victoriaeconomics.time.EconomicSchedule;
import com.bbmurloc.victoriaeconomics.time.EconomicSchedule.Occurrence;
import com.bbmurloc.victoriaeconomics.time.EconomicScheduler.Outcome;
import com.bbmurloc.victoriaeconomics.time.EconomicTime;
import com.bbmurloc.victoriaeconomics.time.EconomicTimeStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

/** Adapts the clock port to the existing transaction-scoped SQLite connection. */
public final class SqliteEconomicTimeStore implements EconomicTimeStore {
    private final SqliteDatabase database;

    public SqliteEconomicTimeStore(SqliteDatabase database) {
        this.database = database;
    }

    @Override
    public EconomicClockState initialize(EconomicCalendar calendar) {
        write().update("""
                UPDATE ve_time_clock SET calendar_version = ?, day_length = ?
                WHERE singleton = 1 AND calendar_version = 0
                """, EconomicCalendar.VERSION, calendar.dayLength());
        var state = load();
        if (!state.calendar().equals(calendar)) {
            throw new IllegalStateException("Economic calendar conflicts with this ledger's persisted day length");
        }
        return state;
    }

    @Override
    public EconomicClockState load() {
        return write().query("SELECT * FROM ve_time_clock WHERE singleton = 1", rows -> {
            if (rows.getInt("calendar_version") != EconomicCalendar.VERSION) {
                throw new IllegalStateException("Unsupported persisted economic calendar version");
            }
            Long boundary = nullableLong(rows, "boundary_tick");
            return new EconomicClockState(new EconomicCalendar(rows.getLong("day_length")),
                    new EconomicTime(rows.getLong("committed_tick")), new EconomicTime(rows.getLong("target_tick")),
                    boundary == null ? null : new EconomicTime(boundary), rows.getLong("remainder_ns"), rows.getBoolean("paused"));
        }).stream().findFirst().orElseThrow(() -> new IllegalStateException("Missing authoritative economic clock row"));
    }

    @Override
    public void save(EconomicClockState state) {
        changed(write().update("""
                UPDATE ve_time_clock SET committed_tick = ?, target_tick = ?, boundary_tick = ?, remainder_ns = ?, paused = ?
                WHERE singleton = 1 AND committed_tick <= ? AND target_tick <= ?
                """, state.committed().tick(), state.target().tick(), state.boundary() == null ? null : state.boundary().tick(),
                state.remainderNanos(), state.paused() ? 1 : 0, state.committed().tick(), state.target().tick()));
    }

    @Override
    public long nextSequence() {
        long previous = write().query("SELECT sequence FROM ve_time_clock WHERE singleton = 1", rows -> rows.getLong(1)).getFirst();
        long sequence = Math.incrementExact(previous);
        changed(write().update("UPDATE ve_time_clock SET sequence = ? WHERE singleton = 1", sequence));
        return sequence;
    }

    @Override
    public Optional<Occurrence> firstDue(EconomicTime atOrBefore) {
        return write().query("""
                SELECT * FROM ve_time_schedule WHERE status = 'ACTIVE' AND due_tick <= ?
                ORDER BY due_tick, registration_sequence LIMIT 1
                """, SqliteEconomicTimeStore::occurrence, atOrBefore.tick()).stream().findFirst();
    }

    private static Occurrence occurrence(ResultSet rows) throws SQLException {
        Long interval = nullableLong(rows, "interval_ticks");
        var schedule = new EconomicSchedule(rows.getString("schedule_id"), rows.getLong("revision"),
                rows.getString("handler_type"), rows.getInt("payload_version"), rows.getString("payload"),
                new EconomicTime(rows.getLong("anchor_tick")), interval == null ? null : new EconomicDuration(interval),
                rows.getLong("first_index"), rows.getLong("work_size"));
        var current = new Occurrence(schedule, rows.getLong("occurrence_index"), rows.getLong("cursor"));
        if (current.scheduledAt().tick() != rows.getLong("due_tick")) {
            throw new IllegalStateException("Persisted schedule due time disagrees with its anchor");
        }
        return current;
    }

    @Override
    public long latestRevision(String id) {
        return write().query("SELECT coalesce(max(revision), 0) FROM ve_time_schedule WHERE schedule_id = ?",
                rows -> rows.getLong(1), id).getFirst();
    }

    @Override
    public void register(Occurrence occurrence, long sequence) {
        var value = occurrence.schedule();
        changed(write().update("""
                INSERT INTO ve_time_schedule VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, 'ACTIVE')
                """, value.id(), value.revision(), value.handlerType(), value.payloadVersion(), value.payload(),
                value.anchor().tick(), value.interval() == null ? null : value.interval().ticks(), value.firstIndex(),
                value.workSize(), occurrence.index(), occurrence.scheduledAt().tick(), sequence));
    }

    @Override
    public boolean cancel(String id, long revision) {
        return write().update("""
                UPDATE ve_time_schedule SET status = 'CANCELLED'
                WHERE schedule_id = ? AND revision = ? AND status = 'ACTIVE' AND cursor = 0
                """, id, revision) == 1;
    }

    @Override
    public void progress(Occurrence current, long cursor) {
        changed(write().update("""
                UPDATE ve_time_schedule SET cursor = ?
                WHERE schedule_id = ? AND revision = ? AND occurrence_index = ? AND cursor = ? AND status = 'ACTIVE'
                """, cursor, current.schedule().id(), current.schedule().revision(), current.index(), current.cursor()));
    }

    @Override
    public void finish(Occurrence current, long sequence, Outcome outcome, Long nextIndex) {
        var schedule = current.schedule();
        long due = current.scheduledAt().tick();
        changed(write().update("INSERT INTO ve_time_completion VALUES (?, ?, ?, ?, ?, ?, ?)",
                schedule.id(), schedule.revision(), current.index(), due, due, sequence, outcome.name()));
        changed(write().update("""
                UPDATE ve_time_schedule SET occurrence_index = ?, due_tick = ?, cursor = 0, status = ?
                WHERE schedule_id = ? AND revision = ? AND occurrence_index = ? AND cursor = ? AND status = 'ACTIVE'
                """, nextIndex == null ? current.index() : nextIndex, nextIndex == null ? due : schedule.due(nextIndex).tick(),
                nextIndex == null ? "FINISHED" : "ACTIVE", schedule.id(), schedule.revision(), current.index(), current.cursor()));
    }

    @Override
    public Optional<String> effect(String key) {
        return write().query("SELECT result FROM ve_time_effect WHERE effect_key = ?", rows -> rows.getString(1), key)
                .stream().findFirst();
    }

    @Override
    public void recordEffect(String key, String result) {
        changed(write().update("INSERT INTO ve_time_effect VALUES (?, ?)", key, result));
    }

    @Override
    public void recordIntent(String key, String payload, EconomicTime at, long sequence) {
        changed(write().update("INSERT INTO ve_time_intent VALUES (?, ?, ?, ?)", key, payload, at.tick(), sequence));
    }

    private SqliteUnitOfWork write() {
        return database.currentWrite();
    }

    private static Long nullableLong(ResultSet rows, String name) throws SQLException {
        long value = rows.getLong(name);
        return rows.wasNull() ? null : value;
    }

    private static void changed(int rows) {
        if (rows != 1) {
            throw new IllegalStateException("Economic time write did not update its expected row");
        }
    }
}
