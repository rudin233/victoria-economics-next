package com.bbmurloc.victoriaeconomics.time;

/** A non-negative logical instant on the ledger's single timeline. */
public record EconomicTime(long tick) implements Comparable<EconomicTime> {
    public EconomicTime {
        if (tick < 0) {
            throw new IllegalArgumentException("Negative economic time");
        }
    }

    public EconomicTime plus(EconomicDuration duration) {
        return new EconomicTime(Math.addExact(tick, duration.ticks()));
    }

    public EconomicDuration since(EconomicTime start) {
        return new EconomicDuration(Math.subtractExact(tick, start.tick));
    }

    @Override
    public int compareTo(EconomicTime other) {
        return Long.compare(tick, other.tick);
    }
}
