package com.bbmurloc.victoriaeconomics.accounting;

/** A positive transaction amount in hundredths of one VE coin. */
public record Money(long minor) {
    public Money {
        if (minor <= 0) throw new IllegalArgumentException("Amount must be positive");
    }

    public static Money parse(String value) {
        if (value == null || !value.matches("[0-9]{1,19}(\\.[0-9]{1,2})?")) {
            throw new IllegalArgumentException("Expected an amount with at most two decimal places");
        }
        return new Money(new java.math.BigDecimal(value).movePointRight(2).longValueExact());
    }
}
