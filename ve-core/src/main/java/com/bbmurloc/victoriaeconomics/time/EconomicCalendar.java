package com.bbmurloc.victoriaeconomics.time;

public record EconomicCalendar(long dayLength) {
    public static final EconomicCalendar DEFAULT = new EconomicCalendar(1_200);
    public static final long NANOS_PER_TICK = 1_000_000_000L;
    public static final int VERSION = 1;

    public EconomicCalendar {
        if (dayLength <= 0) {
            throw new IllegalArgumentException("Day length must be positive");
        }
        Math.multiplyExact(dayLength, 360);
    }

    public enum Unit {
        TICK(0), MINUTE(0), DAY(1), WEEK(7), MONTH(30), QUARTER(90), YEAR(360);

        private final int days;

        Unit(int days) {
            this.days = days;
        }
    }

    public EconomicDuration length(Unit unit) {
        return new EconomicDuration(switch (unit) {
            case TICK -> 1;
            case MINUTE -> 60;
            default -> Math.multiplyExact(dayLength, unit.days);
        });
    }

    public long index(EconomicTime time, Unit unit) {
        return time.tick() / length(unit).ticks();
    }

    public EconomicInterval period(Unit unit, long index) {
        var length = length(unit);
        var start = new EconomicTime(length.times(index).ticks());
        return new EconomicInterval(start, start.plus(length));
    }

    public long tickOfDay(EconomicTime time) {
        return time.tick() % dayLength;
    }
}
