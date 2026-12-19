package com.erp.ledger.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One accounting movement. Exactly one side (debit or credit) is positive.
 * Account identity is opaque to this aggregate; its existence and status
 * will be checked by the posting use case.
 */
public record JournalEntryLine(String accountId, BigDecimal debit, BigDecimal credit) {
    public JournalEntryLine {
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("Account identifier is required");
        }
        Objects.requireNonNull(debit, "Debit is required");
        Objects.requireNonNull(credit, "Credit is required");

        if (debit.signum() < 0 || credit.signum() < 0
                || (debit.signum() > 0) == (credit.signum() > 0)) {
            throw new IllegalArgumentException(
                    "A line must contain exactly one positive debit or credit and one zero");
        }
    }

    public static JournalEntryLine debit(String accountId, BigDecimal amount) {
        return new JournalEntryLine(accountId, amount, BigDecimal.ZERO);
    }

    public static JournalEntryLine credit(String accountId, BigDecimal amount) {
        return new JournalEntryLine(accountId, BigDecimal.ZERO, amount);
    }
}
