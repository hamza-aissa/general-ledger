package com.erp.ledger.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

/** Signed opening/closing balances use debit minus credit, regardless of account type. */
public record LedgerBalance(BigDecimal openingBalance, BigDecimal periodDebits, BigDecimal periodCredits) {
    public LedgerBalance {
        Objects.requireNonNull(openingBalance);
        Objects.requireNonNull(periodDebits);
        Objects.requireNonNull(periodCredits);
        if (periodDebits.signum() < 0 || periodCredits.signum() < 0) {
            throw new IllegalArgumentException("Period movements must be nonnegative");
        }
    }

    public static LedgerBalance zero(LedgerCurrency currency) {
        var zero = currency.normalize(BigDecimal.ZERO);
        return new LedgerBalance(zero, zero, zero);
    }

    public LedgerBalance addOpening(JournalEntryLine line) {
        return new LedgerBalance(openingBalance.add(line.debit()).subtract(line.credit()),
                periodDebits, periodCredits);
    }

    public LedgerBalance addMovement(JournalEntryLine line) {
        return new LedgerBalance(openingBalance, periodDebits.add(line.debit()), periodCredits.add(line.credit()));
    }

    public LedgerBalance plus(LedgerBalance other) {
        return new LedgerBalance(openingBalance.add(other.openingBalance),
                periodDebits.add(other.periodDebits), periodCredits.add(other.periodCredits));
    }

    public BigDecimal closingBalance() {
        return openingBalance.add(periodDebits).subtract(periodCredits);
    }
}
