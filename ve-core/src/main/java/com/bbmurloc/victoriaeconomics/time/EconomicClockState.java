package com.bbmurloc.victoriaeconomics.time;

import java.util.Objects;

/** Committed clock state. A non-null boundary means committed data may be ahead of the stable instant. */
public record EconomicClockState(EconomicCalendar calendar, EconomicTime committed, EconomicTime target,
                                 EconomicTime boundary, long remainderNanos, boolean paused) {
    public EconomicClockState {
        Objects.requireNonNull(calendar);
        if (committed.compareTo(target) > 0 || remainderNanos < 0 || remainderNanos >= EconomicCalendar.NANOS_PER_TICK
                || boundary != null && (boundary.compareTo(committed) <= 0 || boundary.compareTo(target) > 0)) {
            throw new IllegalArgumentException("Invalid persisted clock positions or remainder");
        }
    }

    public long backlog() {
        return target.since(committed).ticks();
    }

    EconomicClockState accept(EconomicDuration ticks, long nanos) {
        long whole = EconomicCalendar.NANOS_PER_TICK;
        long fraction = remainderNanos + nanos % whole;
        var next = target.plus(ticks).plus(new EconomicDuration(Math.addExact(nanos / whole, fraction / whole)));
        return new EconomicClockState(calendar, committed, next, boundary, fraction % whole, paused);
    }

    EconomicClockState at(EconomicTime stable, EconomicTime active) {
        return new EconomicClockState(calendar, stable, target, active, remainderNanos, paused);
    }

    EconomicClockState withPause(boolean value) {
        return new EconomicClockState(calendar, committed, target, boundary, remainderNanos, value);
    }
}
