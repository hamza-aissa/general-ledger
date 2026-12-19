package com.erp.ledger.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/** Fixed monetary unit of one ledger. Fraction digits come from java.util.Currency. */
public record LedgerCurrency(Currency value) {
    public LedgerCurrency {
        Objects.requireNonNull(value, "Currency is required");
        if (value.getDefaultFractionDigits() < 0) {
            throw new IllegalArgumentException("Currency has no supported minor-unit precision: " + value.getCurrencyCode());
        }
    }

    public static LedgerCurrency of(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Currency code is required");
        }
        return new LedgerCurrency(Currency.getInstance(code));
    }

    public String code() {
        return value.getCurrencyCode();
    }

    public int fractionDigits() {
        return value.getDefaultFractionDigits();
    }

    /** Allow redundant trailing zeroes, but never silently round an amount. */
    public BigDecimal normalize(BigDecimal amount) {
        Objects.requireNonNull(amount, "Amount is required");
        try {
            return amount.setScale(fractionDigits(), RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Amount is not representable in " + code()
                    + " with " + fractionDigits() + " fractional digits: " + amount, ex);
        }
    }
}
