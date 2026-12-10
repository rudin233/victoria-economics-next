package com.bbmurloc.victoriaeconomics.time;

/** Elapsed logical ticks, independent of the clock's driver and Minecraft. */
public record EconomicDuration(long ticks) {
    public EconomicDuration {
        if (ticks < 0) {
            throw new IllegalArgumentException("Negative economic duration");
        }
    }

    public EconomicDuration times(long count) {
        if (count < 0) {
            throw new IllegalArgumentException("Negative duration multiplier");
        }
        return new EconomicDuration(Math.multiplyExact(ticks, count));
    }
}
