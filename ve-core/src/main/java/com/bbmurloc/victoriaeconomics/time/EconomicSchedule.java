package com.bbmurloc.victoriaeconomics.time;

import java.util.Objects;

/** A durable definition. A fixed cycle uses the public epoch as anchor; a rolling cycle uses its effective instant. */
public record EconomicSchedule(String id, long revision, String handlerType, int payloadVersion, String payload,
                               EconomicTime anchor, EconomicDuration interval, long firstIndex, long workSize) {
    public EconomicSchedule {
        requireKey(id);
        requireKey(handlerType);
        Objects.requireNonNull(anchor);
        Objects.requireNonNull(payload);
        if (revision < 1 || payloadVersion < 1 || payload.length() > 4096 || workSize < 1 || firstIndex < 0
                || (interval == null ? firstIndex != 0 : interval.ticks() == 0)) {
            throw new IllegalArgumentException("Invalid economic schedule definition");
        }
        due(anchor, interval, firstIndex);
    }

    public EconomicTime due(long index) {
        if (index < firstIndex || interval == null && index != 0) {
            throw new IllegalArgumentException("Invalid occurrence index");
        }
        return due(anchor, interval, index);
    }

    private static EconomicTime due(EconomicTime anchor, EconomicDuration interval, long index) {
        return interval == null ? anchor : anchor.plus(interval.times(index));
    }

    static void requireKey(String key) {
        if (key == null || !key.matches("[a-zA-Z0-9_.:/-]{1,160}")) {
            throw new IllegalArgumentException("Invalid stable economic identifier");
        }
    }

    /** Occurrence identity and its committed progress, independent of actual processing latency. */
    public record Occurrence(EconomicSchedule schedule, long index, long cursor) {
        public Occurrence {
            schedule.due(index);
            if (cursor < 0 || cursor >= schedule.workSize()) {
                throw new IllegalArgumentException("Invalid occurrence cursor");
            }
        }

        public EconomicTime scheduledAt() {
            return schedule.due(index);
        }
    }
}
