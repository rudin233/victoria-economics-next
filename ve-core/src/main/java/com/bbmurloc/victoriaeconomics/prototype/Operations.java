package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.time.EconomicCalendar;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Transactional observations only. Balances and holdings remain in M1. */
public record Operations(long made, long sold, long cost, long revenue, long margin, long cashFlow,
                         long used, long installed, long change, long wages, long loss) {
    public static long day(long tick) { return tick / EconomicCalendar.DEFAULT.dayLength(); }
    private static String ratio(long minor, long n) {
        return n == 0 ? "—" : BigDecimal.valueOf(minor, 2).divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP).toPlainString();
    }
    public String unitCost() { return ratio(cost, made); }
    public String unitMargin() { return ratio(margin, sold); }
    public String utilization() { return percent(used, installed); }
    public static String percent(long count, long total) { return total == 0 ? "—" : ratio(count * 10000, total) + "%"; }
    public long profit() { return margin - loss; }
    static Operations production(long units, long cost, long pay) {
        return new Operations(units,0,cost,0,0,-pay,0,0,units,pay,0);
    }
    static Operations sale(long units, long price, long cost) {
        return new Operations(0,units,0,price,price-cost,price,0,0,-units,0,0);
    }
    static Operations expense(long payment, long arrivals) {
        return new Operations(0,0,0,0,0,-payment,0,0,arrivals,0,0);
    }
    static Operations capacity(long starts, long lines) {
        return new Operations(0,0,0,0,0,0,starts,lines,0,0,0);
    }
}
