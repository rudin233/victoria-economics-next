package com.bbmurloc.victoriaeconomics.time;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.LongRange;
import org.junit.jupiter.api.Test;

import static com.bbmurloc.victoriaeconomics.time.EconomicCalendar.Unit.*;
import static org.assertj.core.api.Assertions.*;

class EconomicCalendarTest {
    @Test
    void usesAnIntegerCalendarAndHalfOpenIntervals() {
        var calendar = EconomicCalendar.DEFAULT;
        assertThat(calendar.length(MINUTE).ticks()).isEqualTo(60);
        assertThat(calendar.length(DAY).ticks()).isEqualTo(1_200);
        assertThat(calendar.length(WEEK).ticks()).isEqualTo(8_400);
        assertThat(calendar.length(MONTH).ticks()).isEqualTo(18_000);
        assertThat(calendar.length(QUARTER).ticks()).isEqualTo(54_000);
        assertThat(calendar.length(SEASON).ticks()).isEqualTo(54_000);
        assertThat(calendar.length(YEAR).ticks()).isEqualTo(216_000);
        var interval = calendar.period(MONTH, 1);
        assertThat(interval.contains(new EconomicTime(18_000))).isTrue();
        assertThat(interval.contains(new EconomicTime(36_000))).isFalse();
        assertThat(calendar.tickOfDay(new EconomicTime(1_201))).isEqualTo(1);
    }

    @Test
    void seasonsAndPeriodsWrapAtTheExactBoundary() {
        for (var calendar : new EconomicCalendar[]{EconomicCalendar.DEFAULT, new EconomicCalendar(23)}) {
            for (var unit : new EconomicCalendar.Unit[]{MONTH, QUARTER, SEASON, YEAR}) {
                long boundary = calendar.length(unit).ticks();
                assertThat(calendar.index(new EconomicTime(boundary - 1), unit)).isZero();
                assertThat(calendar.index(new EconomicTime(boundary), unit)).isEqualTo(1);
                assertThat(calendar.index(new EconomicTime(boundary + 1), unit)).isEqualTo(1);
            }
            var seasons = EconomicCalendar.Season.values();
            for (int i = 0; i < 8; i++) {
                long boundary = calendar.length(SEASON).ticks() * (i + 1);
                assertThat(calendar.season(new EconomicTime(boundary - 1))).isEqualTo(seasons[i % 4]);
                assertThat(calendar.season(new EconomicTime(boundary))).isEqualTo(seasons[(i + 1) % 4]);
                assertThat(calendar.season(new EconomicTime(boundary + 1))).isEqualTo(seasons[(i + 1) % 4]);
            }
        }
    }

    @Test
    void rejectsNegativeInputsAndOverflow() {
        assertThatThrownBy(() -> new EconomicTime(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EconomicDuration(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EconomicInterval(new EconomicTime(2), new EconomicTime(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new EconomicTime(Long.MAX_VALUE).plus(new EconomicDuration(1)))
                .isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> new EconomicCalendar(Long.MAX_VALUE)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> EconomicCalendar.DEFAULT.period(YEAR, Long.MAX_VALUE)).isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> new EconomicSchedule("s", 1, "test", 1, "", new EconomicTime(0), new EconomicDuration(0), 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Property
    void partitioningMonotonicBudgetDoesNotChangeTheTargetOrRemainder(
            @ForAll @LongRange(min = 0, max = 100_000_000_000L) long first,
            @ForAll @LongRange(min = 0, max = 100_000_000_000L) long second) {
        var origin = new EconomicTime(0);
        var zero = new EconomicDuration(0);
        var state = new EconomicClockState(EconomicCalendar.DEFAULT, origin, origin, null, 0, false);
        assertThat(state.accept(zero, first).accept(zero, second)).isEqualTo(state.accept(zero, first + second));
    }

    @Property
    void periodContainsTheTimeFromWhichItsIndexIsComputed(
            @ForAll @LongRange(min = 0, max = 1_000_000_000) long tick,
            @ForAll EconomicCalendar.Unit unit) {
        var calendar = EconomicCalendar.DEFAULT;
        var time = new EconomicTime(tick);
        assertThat(calendar.period(unit, calendar.index(time, unit)).contains(time)).isTrue();
    }
}
