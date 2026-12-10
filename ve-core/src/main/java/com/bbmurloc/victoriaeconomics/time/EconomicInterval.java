package com.bbmurloc.victoriaeconomics.time;

/** Half-open interval [startInclusive, endExclusive). */
public record EconomicInterval(EconomicTime startInclusive, EconomicTime endExclusive) {
    public EconomicInterval {
        endExclusive.since(startInclusive);
    }

    public boolean contains(EconomicTime time) {
        return time.compareTo(startInclusive) >= 0 && time.compareTo(endExclusive) < 0;
    }

    public EconomicDuration duration() {
        return endExclusive.since(startInclusive);
    }
}
